package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static com.questengine.planning.Plans.plan;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import com.questengine.blueprint.CuratedRoadmaps;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Reporting a copy, and what an operator does with the runbook's own SQL (tasks 2.2.7 and 2.2.11). */
class CacheReportIT extends SharedPlansTest {

    @TempDir
    private static Path folder;
    @TempDir
    private Path temporary;

    @Autowired
    private ReadyPlans ready;
    @Autowired
    private CacheSharing choice;
    @Autowired
    private PlanSharing sharing;
    @Autowired
    private ApplicationContext context;

    @DynamicPropertySource
    static void policy(DynamicPropertyRegistry registry) {
        registry.add("quest-engine.policy.location", () -> approvedPolicy(folder));
        // All of a test comes from one address, so that only the limit of a user is met here.
        registry.add("quest-engine.rate-limits.cache-report.per-ip.requests", () -> 1000);
    }

    @Test
    void afterAReportTheSameRequestMissesAndCopiesStay(CapturedOutput output) throws Exception {
        UUID entry = entry();
        ApiClient ann = signIn("ann", ACCEPTED);
        ApiClient bob = signIn("bob", ACCEPTED);
        UUID anns = copyFor("ann");
        UUID bobs = copyFor("bob");
        JsonNode before = ApiClient.body(ann.get("/api/roadmaps/" + anns));

        HttpResponse<String> response = report(ann, anns);

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.body()).isEmpty();
        assertThat(find("bob")).isEqualTo(new ReadyPlan.None());
        assertThat(state()).isEqualTo("REPORTED");
        assertThat(ApiClient.body(ann.get("/api/roadmaps/" + anns))).isEqualTo(before);
        assertThat(bob.get("/api/roadmaps/" + bobs).statusCode()).isEqualTo(200);
        assertThat(jdbc.sql("SELECT roadmap_id FROM cache_events WHERE kind = 'REPORTED' AND entry_id = ?")
                .param(entry).query(UUID.class).single()).isEqualTo(anns);
        assertThat(output.getAll()).contains("Plan cache entry " + entry + " was reported");
    }

    @Test
    void aCopyCountsOnceAlsoAfterARestoreButAnotherCopyCanReportAgain() throws Exception {
        UUID entry = entry();
        ApiClient ann = signIn("ann", ACCEPTED);
        ApiClient bob = signIn("bob", ACCEPTED);
        UUID anns = copyFor("ann");
        UUID bobs = copyFor("bob");
        report(ann, anns);
        assertThat(report(ann, anns).statusCode()).isEqualTo(204);
        assertThat(events("REPORTED")).isEqualTo(1);

        assertThat(operator("Restore", entry)).containsExactly("RESTORED");

        assertThat(report(ann, anns).statusCode()).isEqualTo(204);
        assertThat(state()).isEqualTo("ACTIVE");
        assertThat(find("bob")).isInstanceOf(ReadyPlan.Copy.class);

        assertThat(report(bob, bobs).statusCode()).isEqualTo(204);
        assertThat(state()).isEqualTo("REPORTED");
        assertThat(events("REPORTED")).isEqualTo(2);
    }

    @Test
    void onlyTheOwnerOfACopyCanReportIt() throws Exception {
        entry();
        ApiClient ann = signIn("ann", ACCEPTED);
        ApiClient bob = signIn("bob", ACCEPTED);
        UUID anns = copyFor("ann");
        UUID template = CuratedRoadmaps.load(context, temporary, "go");

        assertError(report(bob, anns), 404, "NOT_FOUND");
        assertError(report(bob, UUID.randomUUID()), 404, "NOT_FOUND");
        assertError(report(bob, template), 404, "NOT_FOUND");
        assertError(bob.post("/api/roadmaps/nonsense/cache-report", null), 400, "BAD_REQUEST");
        UUID own = UUID.fromString(ApiClient.body(bob.post("/api/roadmaps", Map.of("title", "Mine")))
                .get("id").asText());
        assertError(report(bob, own), 409, "CONFLICT");
        assertError(report(new ApiClient(port), anns), 401, "UNAUTHORIZED");
        assertError(ann.send("POST", "/api/roadmaps/" + anns + "/cache-report", null, Map.of()), 403, "FORBIDDEN");
        ann.delete("/api/roadmaps/" + anns);
        assertError(report(ann, anns), 404, "NOT_FOUND");

        assertThat(state()).isEqualTo("ACTIVE");
        assertThat(events("REPORTED")).isZero();
    }

    @Test
    void anEditedCopyCanStillBeReported() throws Exception {
        entry();
        ApiClient ann = signIn("ann", ACCEPTED);
        ReadyPlan.Copy copy = (ReadyPlan.Copy) find("ann");
        shown(copy.roadmapId());
        assertThat(ann.put("/api/roadmaps/" + copy.roadmapId() + "/draft", Map.of("baseVersionId", copy.versionId(),
                "nodes", List.of(Map.of("key", "new:a", "title", "Mine", "tier", 1, "estimatedMinutes", 30,
                        "requiredGoal", true, "checklist", List.of(), "resources", List.of())),
                "edges", List.of())).statusCode()).isEqualTo(200);

        assertThat(report(ann, copy.roadmapId()).statusCode()).isEqualTo(204);

        assertThat(state()).isEqualTo("REPORTED");
    }

    @Test
    void aReportIsLoggedAlsoWhenTheEntryIsGoneAndAWithdrawnOneStaysWithdrawn() throws Exception {
        UUID entry = entry();
        ApiClient ann = signIn("ann", ACCEPTED);
        ApiClient bob = signIn("bob", ACCEPTED);
        UUID anns = copyFor("ann");
        UUID bobs = copyFor("bob");
        operator("Withdraw", entry);

        assertThat(report(ann, anns).statusCode()).isEqualTo(204);
        assertThat(state()).isEqualTo("WITHDRAWN");

        jdbc.sql("DELETE FROM plan_cache").update();
        assertThat(report(bob, bobs).statusCode()).isEqualTo(204);
        assertThat(jdbc.sql("SELECT entry_id || model || generator_version || validation_version || safety_version "
                + "FROM cache_events WHERE kind = 'REPORTED'").query(String.class).list())
                .containsOnly(entry + "model-1gen-1val-1safe-1").hasSize(2);
    }

    @Test
    void theEleventhReportInAnHourIsRefusedForThatUser() throws Exception {
        entry();
        ApiClient ann = signIn("ann", ACCEPTED);
        ApiClient bob = signIn("bob", ACCEPTED);
        UUID anns = copyFor("ann");
        UUID bobs = copyFor("bob");
        for (int i = 0; i < 10; i++) {
            assertError(report(ann, UUID.randomUUID()), 404, "NOT_FOUND");
        }

        JsonNode error = assertError(report(ann, anns), 429, "TOO_MANY_REQUESTS");

        assertThat(error.at("/details/retryAfterSeconds").asInt()).isBetween(1, 3600);
        assertThat(state()).isEqualTo("ACTIVE");
        assertThat(ann.get("/api/roadmaps/" + anns).statusCode()).as("nothing else is limited").isEqualTo(200);
        assertThat(report(bob, bobs).statusCode()).isEqualTo(204);
    }

    @Test
    void aReportThatCannotBeLoggedChangesNothing() throws Exception {
        entry();
        ApiClient ann = signIn("ann", ACCEPTED);
        UUID anns = copyFor("ann");
        jdbc.sql("ALTER TABLE plan_cache ADD CONSTRAINT test_refuses CHECK (state <> 'REPORTED')").update();
        try {
            assertError(report(ann, anns), 500, "INTERNAL_ERROR");
        } finally {
            jdbc.sql("ALTER TABLE plan_cache DROP CONSTRAINT test_refuses").update();
        }

        assertThat(events("REPORTED")).isZero();
        assertThat(state()).isEqualTo("ACTIVE");
    }

    @Test
    void aReportWaitsForACopyBeingMadeAndTheNextRequestMisses() throws Exception {
        entry();
        UUID ann = Jobs.user(jdbc, "ann");
        UUID bob = Jobs.user(jdbc, "bob");
        ApiClient cat = signIn("cat", ACCEPTED);
        UUID cats = copyFor("cat");
        CompletableFuture<Integer> reported = new CompletableFuture<>();

        transaction.executeWithoutResult(status -> {
            assertThat(ready.find(ann, RUST, false, false, () -> VERSIONS)).isInstanceOf(ReadyPlan.Copy.class);
            reported.completeAsync(() -> status(() -> report(cat, cats)));
            blocked();
            assertThat(reported).isNotDone();
        });

        assertThat(reported.get(20, TimeUnit.SECONDS)).isEqualTo(204);
        assertThat(ready.find(bob, RUST, false, false, () -> VERSIONS)).isEqualTo(new ReadyPlan.None());
    }

    @Test
    void aRequestDuringAWithdrawalWaitsAndThenMisses() throws Exception {
        UUID entry = entry();
        UUID ann = Jobs.user(jdbc, "ann");
        CompletableFuture<ReadyPlan> answer = new CompletableFuture<>();

        transaction.executeWithoutResult(status -> {
            assertThat(operator("Withdraw", entry)).containsExactly("WITHDRAWN");
            answer.completeAsync(() -> ready.find(ann, RUST, false, false, () -> VERSIONS));
            blocked();
        });

        assertThat(answer.get(20, TimeUnit.SECONDS)).isEqualTo(new ReadyPlan.None());
        assertThat(count("roadmaps")).isZero();
    }

    /** Whoever comes first, the plan is not served afterwards and cannot be shared again if the report was in time. */
    @RepeatedTest(10)
    void reportingOptingOutAndServingAtOnceNeitherDeadlockNorKeepThePlan() throws Exception {
        ApiClient annsBrowser = optedIn("ann");
        shareAsAnn();
        UUID ann = idOf("ann");
        ApiClient bobsBrowser = signIn("bob", ACCEPTED);
        UUID cat = Jobs.user(jdbc, "cat");
        // The sharer has a copy of their own plan too, so both of their requests need the same user row.
        UUID anns = copyFor("ann");
        UUID bobs = copyFor("bob");
        CyclicBarrier start = new CyclicBarrier(4);
        List<Callable<Object>> work = List.of(
                () -> {
                    start.await();
                    choice.optOut(ann);
                    return "";
                },
                () -> {
                    start.await();
                    return report(bobsBrowser, bobs).statusCode();
                },
                () -> {
                    start.await();
                    return report(annsBrowser, anns).statusCode();
                },
                () -> {
                    start.await();
                    return ready.find(cat, RUST, false, false, () -> VERSIONS);
                });
        try (var executor = Executors.newFixedThreadPool(4)) {
            for (Future<Object> done : executor.invokeAll(work, 30, TimeUnit.SECONDS)) {
                done.get();
            }
        }

        assertThat(count("plan_cache WHERE state <> 'WITHDRAWN'")).isZero();
        assertThat(count("cache_contributions")).isZero();
        assertThat(events("REPORTED")).isEqualTo(2);
        assertThat(events("WITHDRAWN")).isEqualTo(1);
        assertThat(events("SERVED")).isEqualTo(count("roadmaps"));
    }

    @Test
    void theOperatorFindsReadsAndRestoresAReportedEntry() throws Exception {
        UUID entry = entry();
        ApiClient ann = signIn("ann", ACCEPTED);
        UUID anns = copyFor("ann");
        List<String> find = runbook("Find reported entries");
        assertThat(jdbc.sql(find.getFirst()).query().listOfRows()).isEmpty();
        report(ann, anns);

        assertThat(jdbc.sql(find.getFirst()).query().listOfRows()).singleElement()
                .satisfies(row -> assertThat(row).containsEntry("id", entry).containsEntry("topic", "learn rust")
                        .containsEntry("reports", 1L));
        assertThat(jdbc.sql(find.get(1).replace("ROADMAP-ID", anns.toString())).query(UUID.class).single())
                .isEqualTo(entry);
        assertThat(jdbc.sql(runbook("Read the plan").getFirst().replace("ENTRY-ID", entry.toString()))
                .query(String.class).single()).contains("Write a game");

        assertThat(operator("Restore", entry)).containsExactly("RESTORED");
        assertThat(operator("Restore", entry)).as("again").isEmpty();

        assertThat(find("ann")).isInstanceOf(ReadyPlan.Copy.class);
        assertThat(jdbc.sql(runbook("History of an entry").getFirst().replace("ENTRY-ID", entry.toString()))
                .query((row, n) -> row.getString("kind")).list())
                .containsExactly("SHARED", "SERVED", "REPORTED", "RESTORED", "SERVED");
    }

    @Test
    void aWithdrawnPlanIsErasedBlockedUntilItExpiresAndCannotBeRestored() throws Exception {
        optedIn("ann");
        shareAsAnn();
        UUID entry = jdbc.sql("SELECT id FROM plan_cache").query(UUID.class).single();
        Jobs.user(jdbc, "bob");
        UUID bobs = copyFor("bob");

        assertThat(operator("Withdraw", entry)).containsExactly("WITHDRAWN");

        assertThat(operator("Withdraw", entry)).as("again").isEmpty();
        assertThat(operator("Restore", entry)).isEmpty();
        assertThat(operator("Withdraw", UUID.randomUUID())).isEmpty();
        assertThat(count("plan_cache WHERE blueprint IS NULL")).isEqualTo(1);
        assertThat(find("bob")).isEqualTo(new ReadyPlan.None());
        assertThat(count("roadmaps WHERE id = '" + bobs + "'")).as("a copy stays").isEqualTo(1);
        assertThat(jdbc.sql("SELECT reason FROM cache_events WHERE kind = 'WITHDRAWN'").query(String.class).single())
                .isEqualTo("OPERATOR");

        shareAsAnn();
        assertThat(state()).isEqualTo("WITHDRAWN");
        jdbc.sql("UPDATE plan_cache SET expires_at = now()").update();
        shareAsAnn();
        assertThat(state()).isEqualTo("ACTIVE");
    }

    private void shareAsAnn() {
        sharing.on(event(job("ann"), plan(), approved(plan())));
    }

    private ReadyPlan find(String username) {
        return ready.find(idOf(username), RUST, false, false, () -> VERSIONS);
    }

    private UUID copyFor(String username) {
        return shown(((ReadyPlan.Copy) find(username)).roadmapId());
    }

    private String state() {
        return jdbc.sql("SELECT state FROM plan_cache").query(String.class).single();
    }

    private static HttpResponse<String> report(ApiClient client, UUID roadmap) throws Exception {
        return client.post("/api/roadmaps/" + roadmap + "/cache-report", null);
    }

    private static int status(Callable<HttpResponse<String>> request) {
        try {
            return request.call().statusCode();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** The SQL below a heading of the runbook. */
    private static List<String> runbook(String heading) {
        String text;
        try {
            text = Files.readString(Path.of("../../docs/runbooks/plan-cache.md")).replace("\r\n", "\n");
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        String section = Pattern.compile("(?ms)^## " + Pattern.quote(heading) + "$(.*?)(^## |\\z)").matcher(text)
                .results().findFirst().orElseThrow().group(1);
        List<String> sql = Pattern.compile("(?s)```sql\n(.*?);\n```").matcher(section).results()
                .map(block -> block.group(1)).toList();
        assertThat(sql).isNotEmpty();
        return sql;
    }

    /** Runs a statement of the runbook and returns the kinds it logged. */
    private List<String> operator(String heading, UUID entry) {
        return jdbc.sql(runbook(heading).getFirst().replace("ENTRY-ID", entry.toString()))
                .query((row, n) -> row.getString("kind")).list();
    }
}
