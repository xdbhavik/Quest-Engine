package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static com.questengine.planning.Plans.node;
import static com.questengine.planning.Plans.plan;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.ApiClient;
import com.questengine.blueprint.CuratedRoadmaps;
import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.PlanBlueprint.PlanEdge;
import com.questengine.blueprint.StartingLevel;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;

/** Serving a catalog match or a private copy of a shared plan (task 2.2.5). */
class ReadyPlansIT extends SharedPlansTest {

    @Autowired
    private ReadyPlans ready;
    @Autowired
    private ApplicationContext context;
    @TempDir
    private Path temporary;

    @Test
    void aHitIsTheUsersOwnPrivateRoadmapWithTheWholePlan() throws Exception {
        UUID entry = entry();
        ApiClient ann = signIn("ann");

        ReadyPlan.Copy copy = copy(find("ann", rust("  Learn RUST ")));
        assertError(ann.get("/api/roadmaps/" + copy.roadmapId()), 404, "NOT_FOUND");
        shown(copy.roadmapId());

        JsonNode detail = ApiClient.body(ann.get("/api/roadmaps/" + copy.roadmapId()));
        assertThat(detail.get("title").asText()).isEqualTo("Learn RUST");
        assertThat(detail.get("goalText").isNull()).isTrue();
        assertThat(detail.get("visibility").asText()).isEqualTo("PRIVATE");
        assertThat(detail.get("editable").asBoolean()).isTrue();
        assertThat(detail.get("origin").asText()).isEqualTo("CACHE");
        assertThat(detail.get("latestVersionId").asText()).isEqualTo(copy.versionId().toString());
        JsonNode version = detail.get("latestVersion");
        assertThat(version.get("versionNo").asInt()).isEqualTo(1);
        assertThat(version.get("createdBy").asText()).isEqualTo("AI");
        assertThat(version.get("nodes")).hasSize(2);
        // Nodes come in the order of their keys, which are new.
        int last = version.at("/nodes/0/title").asText().equals("The basics") ? 1 : 0;
        JsonNode first = version.get("nodes").get(1 - last);
        JsonNode game = version.get("nodes").get(last);
        PlanBlueprint.PlanNode original = plan().nodes().get(1);
        assertThat(game.get("title").asText()).isEqualTo(original.title());
        assertThat(game.get("description").asText()).isEqualTo(original.description());
        assertThat(game.get("requiredGoal").asBoolean()).isTrue();
        assertThat(game.get("xpValue").asInt()).isPositive();
        assertThat(game.at("/checklist/0/label").asText()).isEqualTo(original.checklist().getFirst().label());
        assertThat(game.at("/resources/0/url").asText()).isEqualTo(Plans.RESOURCE.url());
        assertThat(version.at("/edges/0/from")).isEqualTo(first.get("key"));
        assertThat(version.at("/edges/0/to")).isEqualTo(game.get("key"));

        assertThat(jdbc.sql("SELECT origin FROM roadmap_versions").query(String.class).single()).isEqualTo("CACHE");
        assertThat(jdbc.sql("SELECT entry_id FROM cache_events WHERE kind = 'SERVED' AND roadmap_id = ?")
                .param(copy.roadmapId()).query(UUID.class).single()).isEqualTo(entry);
        assertThat(count("generation_jobs")).as("no work, so nothing to charge").isZero();
        assertThat(detail.toString()).as("nothing says which entry it was").doesNotContain(entry.toString());
    }

    @Test
    void twoUsersCopiesHaveNoKeyIdOrSpellingInCommonAndNeitherReadsTheOther() throws Exception {
        entry();
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");

        ReadyPlan.Copy anns = copy(find("ann", rust("learn rust")));
        ReadyPlan.Copy bobs = copy(find("bob", rust("LEARN  Rust")));
        shown(anns.roadmapId());
        shown(bobs.roadmapId());

        JsonNode one = ApiClient.body(ann.get("/api/roadmaps/" + anns.roadmapId()));
        JsonNode two = ApiClient.body(bob.get("/api/roadmaps/" + bobs.roadmapId()));
        Set<String> common = ids(one);
        assertThat(common).hasSize(5);
        common.retainAll(ids(two));
        assertThat(common).isEmpty();
        assertThat(one.toString()).doesNotContain("LEARN  Rust", "bob");
        assertThat(two.toString()).doesNotContain("learn rust", "ann");
        assertError(bob.get("/api/roadmaps/" + anns.roadmapId()), 404, "NOT_FOUND");
        assertThat(ApiClient.body(bob.get("/api/roadmaps")).get("roadmaps")).hasSize(1);
    }

    @Test
    void theCatalogComesFirstAndACopyOnlyAfterItsRoadmapWasDeclined() {
        UUID template = CuratedRoadmaps.load(context, temporary, "rust");
        entry();
        Jobs.user(jdbc, "ann");

        assertThat(find("ann", RUST)).isEqualTo(new ReadyPlan.Template(template));
        assertThat(count("roadmaps")).isEqualTo(1);
        assertThat(events("SERVED")).isZero();

        copy(ready.find(idOf("ann"), RUST, true, false, () -> VERSIONS));

        jdbc.sql("UPDATE catalog_entries SET active = false").update();
        copy(find("ann", RUST));
    }

    @Test
    void theCatalogAlsoAnswersARequestThatMayNotBeShared() {
        UUID template = CuratedRoadmaps.load(context, temporary, "rust");
        Jobs.user(jdbc, "ann");

        assertThat(find("ann", new PlanRequest("Learn Rust", StartingLevel.BEGINNER, "de", PlanCost.ANY, "my own")))
                .isEqualTo(new ReadyPlan.Template(template));
    }

    static Stream<PlanRequest> privateRequests() {
        return Stream.of(
                new PlanRequest("Learn Rust", StartingLevel.BEGINNER, "en", PlanCost.ANY, "I have bad eyesight"),
                new PlanRequest("Learn Rust", StartingLevel.BEGINNER, "de", PlanCost.ANY, null),
                new PlanRequest(null, StartingLevel.BEGINNER, "en", PlanCost.ANY, null),
                new PlanRequest("Learn Rust", null, "en", PlanCost.ANY, null),
                rust(" "), rust("Learn Rust with me@example.com"), rust("Lose weight with Rust"));
    }

    @ParameterizedTest
    @MethodSource("privateRequests")
    void aPrivateRequestIsNotAnsweredFromTheCache(PlanRequest request) {
        entry();
        Jobs.user(jdbc, "ann");

        assertThat(find("ann", request)).isEqualTo(new ReadyPlan.None());

        assertThat(count("roadmaps")).isZero();
        assertThat(events("SERVED")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"state = 'REPORTED'", "state = 'WITHDRAWN', blueprint = NULL", "expires_at = now()",
            "safety_version = 'safe-0'"})
    void anEntryThatMayNotBeServedLeavesNothingBehind(String change) {
        entry();
        jdbc.sql("UPDATE plan_cache SET " + change).update();
        Jobs.user(jdbc, "ann");

        assertThat(find("ann", RUST)).isEqualTo(new ReadyPlan.None());

        assertThat(count("roadmaps")).isZero();
        assertThat(events("SERVED")).isZero();
    }

    /** As if the rules had become stricter, or the row had been changed by hand. */
    static Stream<PlanBlueprint> badPlans() {
        PlanBlueprint good = plan();
        return Stream.of(
                new PlanBlueprint(good.nodes(), List.of(new PlanEdge("basics", "a-game"),
                        new PlanEdge("a-game", "basics"))),
                new PlanBlueprint(List.of(good.nodes().get(1), good.nodes().get(1)), List.of()),
                plan(node("a-game", "x".repeat(121), "d", "l", Plans.RESOURCE)),
                plan(node("a-game", "Write to secret@example.com", "d", "l", Plans.RESOURCE)));
    }

    @ParameterizedTest
    @MethodSource("badPlans")
    void aStoredPlanIsCheckedAgainBeforeItIsServed(PlanBlueprint bad, CapturedOutput output) throws Exception {
        entry();
        jdbc.sql("UPDATE plan_cache SET blueprint = CAST(? AS jsonb)")
                .param(new ObjectMapper().writeValueAsString(bad)).update();
        Jobs.user(jdbc, "ann");

        assertThat(find("ann", RUST)).isEqualTo(new ReadyPlan.None());

        assertThat(count("roadmaps")).isZero();
        assertThat(output.getAll()).contains("no longer passes the checks").doesNotContain("secret@example.com");
    }

    @Test
    void theCopyAndItsLogEntryAreStoredTogetherOrNotAtAll() {
        entry();
        Jobs.user(jdbc, "ann");
        jdbc.sql("ALTER TABLE cache_events ADD CONSTRAINT test_refuses CHECK (kind <> 'SERVED')").update();
        try {
            assertThatThrownBy(() -> find("ann", RUST)).isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbc.sql("ALTER TABLE cache_events DROP CONSTRAINT test_refuses").update();
        }

        assertThat(count("roadmaps")).isZero();
        assertThat(count("nodes")).isZero();
    }

    @Test
    void anAccountThatIsGoneGetsNothing() {
        entry();

        assertThatThrownBy(() -> ready.find(UUID.randomUUID(), RUST, false, false, () -> VERSIONS))
                .isInstanceOf(AuthenticationCredentialsNotFoundException.class);

        assertThat(count("roadmaps")).isZero();
    }

    @Test
    void anEnrollmentSaysThatThePlanCameFromTheCacheUntilTheCopyIsEdited() throws Exception {
        entry();
        ApiClient ann = signIn("ann");
        ReadyPlan.Copy copy = copy(find("ann", RUST));
        shown(copy.roadmapId());
        String path = "/api/roadmaps/" + copy.roadmapId();

        JsonNode first = enroll(ann, path, copy.versionId().toString());
        assertThat(first.get("planSource").asText()).isEqualTo("CACHED");
        assertThat(first.get("versionId").asText()).isEqualTo(copy.versionId().toString());

        String edited = ApiClient.body(ann.put(path + "/draft", Map.of("baseVersionId", copy.versionId(),
                "nodes", List.of(Map.of("key", "new:a", "title", "Mine", "tier", 1, "estimatedMinutes", 30,
                        "requiredGoal", true, "checklist", List.of(), "resources", List.of())),
                "edges", List.of()))).at("/version/id").asText();
        ann.patch("/api/enrollments/" + first.get("id").asText(), Map.of("status", "ABANDONED"));

        assertThat(enroll(ann, path, edited).get("planSource").asText()).isEqualTo("MANUAL");
        assertThat(jdbc.sql("SELECT plan_source FROM enrollments WHERE status = 'ABANDONED'")
                .query(String.class).single()).isEqualTo("CACHED");
        assertThat(jdbc.sql("SELECT coalesce(origin, 'none') FROM roadmap_versions ORDER BY version_no")
                .query(String.class).list()).containsExactly("CACHE", "none");
        assertThat(ApiClient.body(ann.get(path)).get("origin").asText()).as("it can still be reported")
                .isEqualTo("CACHE");
        assertThat(cache("Learn Rust")).as("the edit stays the user's own").isEqualTo(plan());
    }

    @Test
    void aRemovalThatCameFirstLeavesNothingToServe() throws Exception {
        entry();
        Jobs.user(jdbc, "ann");
        CompletableFuture<ReadyPlan> answer = new CompletableFuture<>();

        transaction.executeWithoutResult(status -> {
            jdbc.sql("DELETE FROM plan_cache").update();
            answer.completeAsync(() -> find("ann", RUST));
            blocked();
        });

        assertThat(answer.get(20, TimeUnit.SECONDS)).isEqualTo(new ReadyPlan.None());
        assertThat(count("roadmaps")).isZero();
    }

    @Test
    void manyUsersAtOnceEachGetACopy() throws Exception {
        entry();
        List<Callable<ReadyPlan>> calls = IntStream.range(0, 20).mapToObj(i -> Jobs.user(jdbc, "user" + i))
                .<Callable<ReadyPlan>>map(user -> () -> ready.find(user, RUST, false, false, () -> VERSIONS)).toList();
        try (var executor = Executors.newFixedThreadPool(8)) {
            assertThat(executor.invokeAll(calls)).map(future -> future.get()).doesNotHaveDuplicates()
                    .allMatch(ReadyPlan.Copy.class::isInstance);
        }

        assertThat(count("roadmaps")).isEqualTo(20);
        assertThat(events("SERVED")).isEqualTo(20);
    }

    private ReadyPlan find(String username, PlanRequest request) {
        return ready.find(idOf(username), request, false, false, () -> VERSIONS);
    }

    private static ReadyPlan.Copy copy(ReadyPlan plan) {
        assertThat(plan).isInstanceOf(ReadyPlan.Copy.class);
        return (ReadyPlan.Copy) plan;
    }

    private PlanBlueprint cache(String topic) {
        return transaction.execute(status -> cache.find(Plans.shareable(rust(topic)), VERSIONS)).orElseThrow()
                .blueprint();
    }

    private static JsonNode enroll(ApiClient client, String path, String version) throws Exception {
        var response = client.post(path + "/enroll", Map.of("versionId", version, "startingLevel", "BEGINNER",
                "confirmedNodeKeys", List.of()));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return ApiClient.body(response);
    }

    /** The IDs of the roadmap and the version, and the keys of nodes and checklist items. */
    private static Set<String> ids(JsonNode detail) {
        Set<String> ids = new HashSet<>();
        ids.add(detail.get("id").asText());
        ids.add(detail.at("/latestVersion/id").asText());
        detail.at("/latestVersion/nodes").forEach(node -> {
            ids.add(node.get("key").asText());
            node.get("checklist").forEach(item -> ids.add(item.get("key").asText()));
        });
        return ids;
    }
}
