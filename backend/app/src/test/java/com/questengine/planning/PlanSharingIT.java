package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static com.questengine.planning.Jobs.input;
import static com.questengine.planning.Plans.node;
import static com.questengine.planning.Plans.plan;
import static com.questengine.planning.Plans.shareable;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.PlanBlueprint.PlanEdge;
import com.questengine.identity.PolicyFixtures;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/** Which plans are shared, and by whom (tasks 2.2.3, 2.2.4, 2.2.6 and 2.2.8). Version 2 of a made-up policy holds. */
@Import(FakeHandler.Beans.class)
@TestPropertySource(properties = "quest-engine.jobs.poll=50ms")
class PlanSharingIT extends SharedPlansTest {

    private static final Map<String, Object> ACCEPTED = Map.of("acceptedPolicyVersion", 2);

    @TempDir
    private static Path folder;

    @Autowired
    private PlanSharing sharing;
    @Autowired
    private CacheSharing choice;
    @Autowired
    private ReadyPlans ready;
    @Autowired
    private JobService jobs;
    @Autowired
    private FakeHandler handler;
    @Autowired
    private ApplicationEventPublisher publisher;

    @DynamicPropertySource
    static void policy(DynamicPropertyRegistry registry) {
        PolicyFixtures files = new PolicyFixtures(folder).approved(1, "Made-up text 1.").approved(2, "Made-up text 2.");
        registry.add("quest-engine.policy.location", files::location);
    }

    @BeforeEach
    void idle() {
        handler.reset();
    }

    @Test
    void thePlanOfAUserWhoOptedInAnswersOthersAndNamesNobody() throws Exception {
        ApiClient ann = signIn("ann", ACCEPTED);
        assertThat(ApiClient.body(ann.get("/api/me")).get("cacheSharing").asBoolean()).isFalse();
        assertThat(share(ann, true)).isEqualTo(204);
        assertThat(ApiClient.body(ann.get("/api/me")).get("cacheSharing").asBoolean()).isTrue();

        UUID job = generate("ann");

        Await.until("the plan to be shared", () -> count("plan_cache") == 1);
        assertThat(jdbc.sql("SELECT c.user_id FROM cache_contributions c JOIN plan_cache p ON p.id = c.entry_id")
                .query(UUID.class).single()).isEqualTo(idOf("ann"));
        assertThat(events("SHARED")).isEqualTo(1);

        ApiClient bob = signIn("bob", ACCEPTED);
        ReadyPlan copy = ready.find(idOf("bob"), RUST, false, VERSIONS);
        assertThat(copy).isInstanceOf(ReadyPlan.Copy.class);
        String seen = bob.get("/api/roadmaps/" + ((ReadyPlan.Copy) copy).roadmapId()).body()
                + bob.get("/api/me").body();
        String rows = jdbc.sql("SELECT to_jsonb(p)::text FROM plan_cache p UNION ALL "
                + "SELECT to_jsonb(e)::text FROM cache_events e").query(String.class).list().toString();
        for (String trace : List.of(idOf("ann").toString(), "\"ann\"", "ann@example.com", job.toString())) {
            assertThat(seen).doesNotContain(trace);
            assertThat(rows).doesNotContain(trace);
        }
    }

    @Test
    void nothingIsSharedWithoutAnOptIn() throws Exception {
        signIn("ann", ACCEPTED);

        publish(job("ann"), plan(), approved(plan()));

        nothingShared();
    }

    @Test
    void whatWasAskedForBeforeTheOptInStaysPrivate() throws Exception {
        ApiClient ann = signIn("ann", ACCEPTED);
        UUID job = job("ann");
        share(ann, true);

        publish(job, plan(), approved(plan()));

        nothingShared();
    }

    @Test
    void anOldAcceptancePausesSharingUntilItIsRenewedAndTheAppIsNotBlocked() throws Exception {
        ApiClient ann = signIn("ann", ACCEPTED);
        share(ann, true);
        jdbc.sql("UPDATE policy_acceptances SET version = 1").update();
        UUID paused = job("ann");

        publish(paused, plan(), approved(plan()));

        nothingShared();
        assertThat(ann.get("/api/roadmaps").statusCode()).isEqualTo(200);
        assertThat(ApiClient.body(ann.get("/api/me")).at("/policy/accepted").asBoolean()).isFalse();
        assertError(ann.put("/api/me/cache-sharing", Map.of("enabled", true)), 409, "POLICY_NOT_ACCEPTED");

        assertThat(ann.post("/api/me/policy-acceptances", Map.of("version", 2)).statusCode()).isEqualTo(200);
        publish(paused, plan(), approved(plan()));
        nothingShared();

        publish(job("ann"), plan(), approved(plan()));
        assertThat(count("plan_cache")).isEqualTo(1);
    }

    static Stream<SafetyApproval> otherApprovals() {
        return Stream.of(null,
                new SafetyApproval(plan(), "safe-0"),
                approved(plan(node("a-game", "Edited", "d", "l", Plans.RESOURCE))));
    }

    @ParameterizedTest
    @MethodSource("otherApprovals")
    void aPlanWithoutItsOwnSafetyApprovalIsNeverStored(SafetyApproval approval) throws Exception {
        optedIn("ann");

        publish(job("ann"), plan(), approval);

        nothingShared();
    }

    static Stream<PlanBlueprint> unfitPlans() {
        return Stream.of(
                plan(node("a-game", "Write to secret@example.com", "d", "l", Plans.RESOURCE)),
                plan(node("a-game", "A diet for secret", "d", "l", Plans.RESOURCE)),
                new PlanBlueprint(plan().nodes(), List.of(new PlanEdge("basics", "a-game"),
                        new PlanEdge("a-game", "basics"))));
    }

    @ParameterizedTest
    @MethodSource("unfitPlans")
    void aPlanThatFailsScreeningOrValidationIsNeverStored(PlanBlueprint unfit, CapturedOutput output)
            throws Exception {
        optedIn("ann");

        publish(job("ann"), unfit, approved(unfit));

        nothingShared();
        assertThat(output.getAll()).contains("stays private").doesNotContain("secret");
    }

    @ParameterizedTest
    @ValueSource(strings = {"kind = 'REPLAN'", "kind = 'EXPAND'", "status = 'QUEUED'",
            "status = 'FAILED', error_code = 'X'"})
    void onlyAFinishedGenerationIsShared(String change) throws Exception {
        optedIn("ann");
        UUID job = job("ann");
        jdbc.sql("UPDATE generation_jobs SET " + change).update();

        publish(job, plan(), approved(plan()));
        publish(UUID.randomUUID(), plan(), approved(plan()));

        nothingShared();
    }

    @Test
    void aResultThatIsRolledBackIsNotShared() throws Exception {
        optedIn("ann");
        UUID job = job("ann");

        transaction.executeWithoutResult(status -> {
            publisher.publishEvent(event(job, plan(), approved(plan())));
            status.setRollbackOnly();
        });

        nothingShared();
    }

    /** The second table fails after the entry and its event were written, so both must go too. */
    @ParameterizedTest
    @ValueSource(strings = {"plan_cache", "cache_contributions"})
    void aFailureOfTheCacheLeavesTheJobSucceededAndNothingHalfShared(String table, CapturedOutput output)
            throws Exception {
        optedIn("ann");
        jdbc.sql("ALTER TABLE " + table + " ADD CONSTRAINT test_refuses CHECK (created_at IS NULL)").update();
        try {
            UUID job = generate("ann");
            Await.until("the failure", () -> output.getAll().contains("could not be shared"));

            assertThat(jdbc.sql("SELECT status FROM generation_jobs WHERE id = ?").param(job)
                    .query(String.class).single()).isEqualTo("SUCCEEDED");
            assertThat(jdbc.sql("SELECT attempts FROM generation_jobs").query(Integer.class).single()).isEqualTo(1);
        } finally {
            jdbc.sql("ALTER TABLE " + table + " DROP CONSTRAINT test_refuses").update();
        }
        nothingShared();
        assertThat(output.getAll()).doesNotContainIgnoringCase("learn rust").doesNotContain("Write a game");
    }

    @Test
    void twentyUsersSharingTheSameRequestAtOnceMakeOneEntryWithOneContributor() throws Exception {
        List<UUID> made = IntStream.range(0, 20).mapToObj(i -> {
            Jobs.user(jdbc, "user" + i);
            jdbc.sql("INSERT INTO policy_acceptances (user_id, version) VALUES (?, 2)").param(idOf("user" + i))
                    .update();
            transaction.executeWithoutResult(status -> choice.optIn(idOf("user" + i)));
            return job("user" + i);
        }).toList();
        List<Callable<Void>> calls = made.stream().<Callable<Void>>map(job -> () -> {
            sharing.on(event(job, plan(), approved(plan())));
            return null;
        }).toList();
        try (var executor = Executors.newFixedThreadPool(8)) {
            for (var future : executor.invokeAll(calls)) {
                future.get();
            }
        }

        assertThat(count("plan_cache")).isEqualTo(1);
        assertThat(count("cache_contributions")).isEqualTo(1);
        assertThat(events("SHARED")).isEqualTo(1);
    }

    @Test
    void optingInAgainKeepsTheFirstTime() throws Exception {
        ApiClient ann = optedIn("ann");
        Object first = jdbc.sql("SELECT cache_sharing_since FROM users WHERE username = 'ann'").query().singleValue();

        assertThat(share(ann, true)).isEqualTo(204);

        assertThat(jdbc.sql("SELECT cache_sharing_since FROM users WHERE username = 'ann'").query().singleValue())
                .isEqualTo(first);
    }

    /** A request to opt in can wait behind one to opt out. What was asked for meanwhile is from before the opt-in. */
    @Test
    void theOptInCountsFromWhenItTookEffectNotFromWhenItWasSent() throws Exception {
        signIn("ann", ACCEPTED);
        UUID ann = idOf("ann");
        CompletableFuture<Void> optIn = new CompletableFuture<>();
        UUID job = transaction.execute(status -> {
            jdbc.sql("SELECT id FROM users WHERE id = ? FOR UPDATE").param(ann).query(UUID.class).single();
            optIn.completeAsync(() -> {
                choice.optIn(ann);
                return null;
            });
            blocked();
            UUID made = job("ann");
            jdbc.sql("UPDATE generation_jobs SET created_at = clock_timestamp()").update();
            return made;
        });
        optIn.get(20, TimeUnit.SECONDS);

        publish(job, plan(), approved(plan()));

        nothingShared();
    }

    @Test
    void oneUsersChoiceIsNotAnothers() throws Exception {
        optedIn("ann");
        ApiClient bob = signIn("bob", ACCEPTED);

        publish(job("bob"), plan(), approved(plan()));

        nothingShared();
        assertThat(ApiClient.body(bob.get("/api/me")).get("cacheSharing").asBoolean()).isFalse();
    }

    @Test
    void choosingNeedsAnAnswerASessionAndAnAccount() throws Exception {
        ApiClient ann = signIn("ann", ACCEPTED);
        assertError(ann.put("/api/me/cache-sharing", "{}"), 400, "VALIDATION_FAILED");
        assertError(ann.put("/api/me/cache-sharing", "{\"enabled\":\"true\"}"), 400, "MALFORMED_JSON");
        assertError(ann.put("/api/me/cache-sharing", "{\"enabled\":true,\"userId\":\"x\"}"), 400, "MALFORMED_JSON");
        assertError(new ApiClient(port).put("/api/me/cache-sharing", Map.of("enabled", true)), 401, "UNAUTHORIZED");

        jdbc.sql("DELETE FROM users WHERE username = 'ann'").update();
        assertError(ann.put("/api/me/cache-sharing", Map.of("enabled", true)), 401, "UNAUTHORIZED");
    }

    @Test
    void anEventNeverPrintsWhatItHolds() {
        assertThat(event(UUID.randomUUID(), plan(), approved(plan())).toString() + approved(plan()))
                .doesNotContain("learn rust", "Write a game");
    }

    private static SafetyApproval approved(PlanBlueprint plan) {
        return new SafetyApproval(plan, VERSIONS.safety());
    }

    private static PlanGenerated event(UUID job, PlanBlueprint plan, SafetyApproval approval) {
        return new PlanGenerated(job, shareable(RUST), VERSIONS, plan, approval);
    }

    private void publish(UUID job, PlanBlueprint plan, SafetyApproval approval) {
        transaction.executeWithoutResult(status -> publisher.publishEvent(event(job, plan, approval)));
    }

    /** Runs a job through the real worker. The step that saves its result says that a plan was made. */
    private UUID generate(String username) {
        handler.will(job -> new JobOutcome.Succeeded(() -> {
            publisher.publishEvent(event(job.id(), plan(), approved(plan())));
            return null;
        }));
        return jobs.submit(idOf(username), JobKind.GENERATE, input("{}"), UUID.randomUUID().toString()).job().id();
    }

    /** A generation that has succeeded. */
    private UUID job(String username) {
        return jdbc.sql("INSERT INTO generation_jobs (user_id, kind, status, input_json, client_request_key, "
                        + "deadline_at) VALUES (?, 'GENERATE', 'SUCCEEDED', '{}', ?, now() + interval '1 minute') RETURNING id")
                .params(idOf(username), UUID.randomUUID().toString()).query(UUID.class).single();
    }

    private ApiClient optedIn(String username) throws Exception {
        ApiClient client = signIn(username, ACCEPTED);
        assertThat(share(client, true)).isEqualTo(204);
        return client;
    }

    private static int share(ApiClient client, boolean enabled) throws Exception {
        return client.put("/api/me/cache-sharing", Map.of("enabled", enabled)).statusCode();
    }

    private void nothingShared() {
        assertThat(count("plan_cache")).isZero();
        assertThat(count("cache_contributions")).isZero();
        assertThat(count("cache_events")).isZero();
    }
}
