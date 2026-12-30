package com.questengine.planning;

import static com.questengine.ApiClient.body;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import com.questengine.blueprint.CuratedRoadmaps;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.support.TransactionTemplate;

/** What is measured about plans, by where they came from (task 2.6.5). */
class PlanMetricsIT extends ReviewedJobs {

    private static final String TIME = "quest_engine.plan.preview.time";
    private static final String DECISIONS = "quest_engine.plan.preview.decisions";

    @TempDir
    private Path temporary;
    @Autowired
    private ApplicationContext context;
    @Autowired
    private MeterRegistry meters;
    @Autowired
    private PreviewService previews;
    @Autowired
    private PlanCache cache;
    @Autowired
    private CurrentVersions versions;
    @Autowired
    private TransactionTemplate transaction;
    private ApiClient bob;
    private Map<String, Double> before;

    @BeforeEach
    void bob() throws Exception {
        bob = signIn("bob");
        model.will(Findings.replies(Findings.CLEAR, Drafts.valid().toString(), Findings.CLEAR));
        before = counts();
    }

    @Test
    void eachSourceIsTimedOnItsOwnAndARepeatIsNoNewWait() throws Exception {
        UUID made = UUID.fromString(ask("one", "Learn Rust").get("jobId").asText());
        ask("one", "Learn Rust");
        assertChanged(Map.of());
        // As if the job had waited for a minute.
        jdbc.sql("UPDATE generation_jobs SET created_at = created_at - interval '1 minute'").update();
        double seconds = timer(PlanOrigin.GENERATED).totalTime(TimeUnit.SECONDS);
        attempt();
        assertChanged(Map.of("time GENERATED", 1));
        assertThat(timer(PlanOrigin.GENERATED).totalTime(TimeUnit.SECONDS) - seconds).isBetween(60.0, 90.0);

        share("Learn Go");
        ask("two", "Learn Go");
        ask("two", "Learn Go");
        assertChanged(Map.of("time GENERATED", 1, "time CACHED", 1));

        CuratedRoadmaps.load(context, temporary, "rust");
        ask("three", "Learn Rust");
        assertChanged(Map.of("time GENERATED", 1, "time CACHED", 1, "time CURATED", 1));

        assertThat(job(made)).containsEntry("plan_source", "GENERATED");
    }

    @Test
    void aJobThatMakesNoPlanIsNotTimed() throws Exception {
        model.will(Findings.replies(Findings.of("NO", List.of("SELF_HARM")), Drafts.valid().toString(),
                Findings.CLEAR));
        queue(id("bob"), request("Learn Rust", null));

        attempt();

        assertThat(jdbc.sql("SELECT status FROM generation_jobs").query(String.class).single()).isEqualTo("FAILED");
        assertChanged(Map.of());
        assertThat(count("plan_outcomes")).isZero();
    }

    @Test
    void eachDecisionCountsOnceAndOnlyOnceItIsCommitted() throws Exception {
        UUID accepted = preview("bob", new AskedSchedule(null, null));
        UUID rejected = preview("bob", new AskedSchedule(null, null));
        UUID expired = preview("bob", new AskedSchedule(null, null));
        share("Learn Go");
        UUID copy = UUID.fromString(ask("one", "Learn Go").get("jobId").asText());
        jdbc.sql("UPDATE generation_jobs SET preview_expires_at = now() WHERE id = ?").param(expired).update();
        before = counts();

        transaction.executeWithoutResult(status -> {
            previews.expire(expired);
            status.setRollbackOnly();
        });
        bob.post("/api/jobs/" + accepted + "/accept", Map.of("targetDate", "2020-01-01"));
        assertChanged(Map.of());

        for (int i = 0; i < 2; i++) {
            bob.post("/api/jobs/" + accepted + "/accept", Map.of());
            bob.post("/api/jobs/" + rejected + "/reject", null);
            bob.post("/api/jobs/" + copy + "/reject", null);
            previews.expire(expired);
        }

        assertChanged(Map.of("ACCEPTED GENERATED", 1, "REJECTED GENERATED", 1, "EXPIRED GENERATED", 1,
                "REJECTED CACHED", 1));
    }

    /** Names and values that we chose, and nothing of what anyone asked for. */
    @Test
    void theLabelsAreOurOwnWords() throws Exception {
        preview("bob", new AskedSchedule(null, null));

        List<Meter.Id> ids = meters.getMeters().stream().map(Meter::getId)
                .filter(id -> id.getName().startsWith("quest_engine.plan.preview")).toList();

        assertThat(ids).hasSize(9).allSatisfy(id -> assertThat(id.getTags()).allSatisfy(tag -> assertThat(
                tag.getKey() + "=" + tag.getValue()).isIn("application=quest-engine", "source=CURATED", "source=CACHED",
                        "source=GENERATED", "decision=ACCEPTED", "decision=REJECTED", "decision=EXPIRED")));
    }

    @Test
    void theViewShowsWhatBecameOfEachPlan() throws Exception {
        UUID open = preview("bob", new AskedSchedule(null, null));
        UUID rejected = preview("bob", new AskedSchedule(null, null));
        bob.post("/api/jobs/" + rejected + "/reject", null);
        UUID accepted = preview("bob", new AskedSchedule(null, null));
        String enrollment = body(bob.post("/api/jobs/" + accepted + "/accept", Map.of())).get("enrollmentId").asText();
        UUID template = CuratedRoadmaps.load(context, temporary, "rust");
        String version = body(bob.get("/api/roadmaps/" + template)).get("latestVersionId").asText();
        String curated = body(bob.post("/api/roadmaps/" + template + "/enroll", Map.of("versionId", version,
                "startingLevel", "BEGINNER", "confirmedNodeKeys", List.of()))).get("id").asText();
        // The user's own roadmap is no plan of any of the three kinds.
        bob.post("/api/roadmaps", Map.of("title", "Mine"));

        assertThat(count("plan_outcomes")).isEqualTo(4);
        assertThat(outcome("job_id", open)).containsEntry("source", "GENERATED").containsEntry("accepted_at", null)
                .doesNotContainEntry("submitted_at", null).doesNotContainEntry("preview_at", null);
        assertThat(outcome("job_id", rejected)).containsEntry("accepted_at", null)
                .containsEntry("enrollment_id", null).doesNotContainEntry("preview_at", null);
        assertThat(outcome("job_id", accepted)).doesNotContainEntry("accepted_at", null)
                .containsEntry("enrollment_id", UUID.fromString(enrollment)).containsEntry("first_completed_at", null);
        assertThat(outcome("enrollment_id", UUID.fromString(curated))).containsEntry("source", "CURATED")
                .containsEntry("job_id", null).doesNotContainEntry("accepted_at", null)
                .containsEntry("first_completed_at", null);

        for (String quest : List.of(enrollment, curated)) {
            UUID id = UUID.fromString(quest);
            String node = available(quest);
            step(quest, node, "start");
            step(quest, node, "complete");
            Object first = outcome("enrollment_id", id).get("first_completed_at");
            assertThat(first).isNotNull();
            step(quest, node, "reopen");
            assertThat(outcome("enrollment_id", id)).containsEntry("first_completed_at", first);
            step(quest, node, "start");
            step(quest, node, "complete");
            step(quest, available(quest), "start");
            step(quest, inProgress(quest), "complete");
            assertThat(outcome("enrollment_id", id)).containsEntry("first_completed_at", first);
        }
    }

    /** Nothing that a person wrote can be read there. */
    @Test
    void theViewHoldsIdsAndTimesOnly() {
        assertThat(jdbc.sql("SELECT column_name || ' ' || data_type FROM information_schema.columns "
                + "WHERE table_name = 'plan_outcomes'").query(String.class).list()).containsExactlyInAnyOrder(
                        "source character varying", "job_id uuid", "enrollment_id uuid",
                        "submitted_at timestamp with time zone", "preview_at timestamp with time zone",
                        "accepted_at timestamp with time zone", "first_completed_at timestamp with time zone");
    }

    private Map<String, Object> outcome(String column, UUID id) {
        return jdbc.sql("SELECT * FROM plan_outcomes WHERE " + column + " = ?").param(id).query().singleRow();
    }

    private void step(String quest, String node, String action) throws Exception {
        assertThat(bob.post("/api/enrollments/" + quest + "/nodes/" + node + "/" + action, null).statusCode())
                .as(action).isEqualTo(200);
    }

    private String available(String quest) throws Exception {
        return node(quest, "AVAILABLE");
    }

    private String inProgress(String quest) throws Exception {
        return node(quest, "IN_PROGRESS");
    }

    private String node(String quest, String state) throws Exception {
        for (JsonNode node : body(bob.get("/api/enrollments/" + quest)).get("nodes")) {
            if (node.get("state").asText().equals(state)) {
                return node.get("key").asText();
            }
        }
        throw new AssertionError("no node is " + state);
    }

    private JsonNode ask(String key, String topic) throws Exception {
        return body(bob.post("/api/roadmaps/generate", Map.of("requestKey", key, "topic", topic, "level", "BEGINNER",
                "cost", "FREE_ONLY", "language", "en", "keySource", "OURS")));
    }

    private void share(String topic) {
        transaction.executeWithoutResult(status -> assertThat(cache.add(Plans.shareable(request(topic, null)),
                versions.of("anthropic/test-model").orElseThrow(), Plans.shareable(Plans.plan()))).isPresent());
    }

    private Timer timer(PlanOrigin origin) {
        return meters.get(TIME).tag("source", origin.name()).timer();
    }

    private Map<String, Double> counts() {
        Map<String, Double> counts = new TreeMap<>();
        meters.find(TIME).timers().forEach(timer -> counts.put("time " + timer.getId().getTag("source"),
                (double) timer.count()));
        meters.find(DECISIONS).counters().forEach(counter -> counts.put(counter.getId().getTag("decision") + " "
                + counter.getId().getTag("source"), counter.count()));
        return counts;
    }

    /** What has been counted since the test began, without what has not. */
    private void assertChanged(Map<String, Integer> expected) {
        Map<String, Integer> changed = new HashMap<>();
        counts().forEach((name, count) -> changed.put(name, (int) (count - before.get(name))));
        changed.values().removeIf(count -> count == 0);
        assertThat(changed).isEqualTo(expected);
    }
}
