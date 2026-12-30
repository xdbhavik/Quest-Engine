package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static com.questengine.ApiClient.body;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Accepting a preview starts its plan once and wholly, or not at all (task 2.6.3). */
class PreviewAcceptIT extends ReviewedJobs {

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);
    private static final AskedSchedule NO_WISHES = new AskedSchedule(null, null);

    private ApiClient bob;

    @BeforeEach
    void bob() throws Exception {
        bob = signIn("bob");
        model.will(Findings.replies(Findings.CLEAR, Drafts.valid().toString(), Findings.CLEAR));
    }

    @Test
    void thePlanBecomesAnOrdinaryRoadmapWithARunningQuest() throws Exception {
        UUID job = preview("bob", NO_WISHES);
        String roadmap = body(bob.get("/api/jobs/" + job + "/preview")).get("roadmapId").asText();
        assertError(bob.get("/api/roadmaps/" + roadmap), 404, "NOT_FOUND");

        HttpResponse<String> response = accept(bob, job, null, null);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        String enrollment = body(response).get("enrollmentId").asText();
        JsonNode quest = body(bob.get("/api/enrollments/" + enrollment));
        assertThat(quest.get("roadmapId").asText()).isEqualTo(roadmap);
        assertThat(quest.get("versionId").asText()).isEqualTo(job(job).get("result_version_id").toString());
        assertThat(quest.get("planSource").asText()).isEqualTo("GENERATED");
        assertThat(quest.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(quest.get("startingLevel").asText()).isEqualTo("BEGINNER");
        assertThat(quest.get("freeOnly").asBoolean()).isTrue();
        assertThat(quest.get("language").asText()).isEqualTo("en");
        assertThat(quest.get("dailyMinutes").asInt()).isEqualTo(60);
        assertThat(quest.get("healthNotice").isNull()).isTrue();
        assertThat(quest.get("nodes")).hasSize(10)
                .filteredOn(node -> node.get("state").asText().equals("AVAILABLE")).hasSize(1);
        assertThat(bob.get("/api/roadmaps/" + roadmap).statusCode()).isEqualTo(200);
        assertThat(body(bob.get("/api/roadmaps")).get("roadmaps")).hasSize(1);

        JsonNode state = body(bob.get("/api/jobs/" + job));
        assertThat(state.get("previewState").asText()).isEqualTo("ACCEPTED");
        assertThat(state.get("enrollmentId").asText()).isEqualTo(enrollment);
        JsonNode closed = assertError(bob.get("/api/jobs/" + job + "/preview"), 409, "PREVIEW_UNAVAILABLE");
        assertThat(closed.at("/details/state").asText()).isEqualTo("ACCEPTED");
        assertThat(closed.at("/details/enrollmentId").asText()).isEqualTo(enrollment);
        Jobs.assertCountersMatchJobs(jdbc);
    }

    @Test
    void theScheduleThatIsSentNowCountsAndThePlanStaysAsItIs() throws Exception {
        UUID job = preview("bob", new AskedSchedule(30, TODAY.plusDays(4)));
        int calls = model.calls().size();

        String enrollment = body(accept(bob, job, 45, TODAY.plusDays(90))).get("enrollmentId").asText();

        JsonNode quest = body(bob.get("/api/enrollments/" + enrollment));
        assertThat(quest.get("dailyMinutes").asInt()).isEqualTo(45);
        assertThat(quest.get("targetDate").asText()).isEqualTo(TODAY.plusDays(90).toString());
        assertThat(quest.at("/pace/shortfallMinutes").asInt()).isZero();
        assertThat(model.calls()).as("nothing is generated again").hasSize(calls);
        assertThat(count("generation_jobs")).isOne();
    }

    @Test
    void aValueThatIsLeftOutIsNoneAndNotTheOneAskedForBefore() throws Exception {
        UUID job = preview("bob", new AskedSchedule(30, TODAY.plusDays(4)));

        String enrollment = body(accept(bob, job, null, null)).get("enrollmentId").asText();

        JsonNode quest = body(bob.get("/api/enrollments/" + enrollment));
        assertThat(quest.get("dailyMinutes").asInt()).isEqualTo(60);
        assertThat(quest.get("targetDate").isNull()).isTrue();
    }

    @Test
    void aScheduleThatCannotBeIsRefusedAndThePreviewStaysOpen() throws Exception {
        UUID job = preview("bob", NO_WISHES);

        JsonNode past = assertError(accept(bob, job, null, TODAY.minusDays(2)), 400, "VALIDATION_FAILED");
        assertThat(past.at("/details/fields/0/field").asText()).isEqualTo("targetDate");
        assertError(accept(bob, job, null, TODAY.plusYears(11)), 400, "VALIDATION_FAILED");
        assertError(accept(bob, job, 0, null), 400, "VALIDATION_FAILED");
        assertError(accept(bob, job, 1441, null), 400, "VALIDATION_FAILED");
        assertError(bob.post("/api/jobs/" + job + "/accept", "{\"targetDate\":\"soon\"}"), 400, "MALFORMED_JSON");
        assertError(bob.post("/api/jobs/" + job + "/accept", null), 400, "MALFORMED_JSON");

        assertStillOpen(job);
        assertThat(accept(bob, job, null, null).statusCode()).isEqualTo(201);
    }

    @Test
    void twentyRequestsAtOnceStartOneQuest() throws Exception {
        UUID job = preview("bob", NO_WISHES);
        // Signed in before, so that they really meet.
        List<Callable<HttpResponse<String>>> requests = new ArrayList<>();
        for (ApiClient client : Collections.nCopies(20, bob).stream().map(this::again).toList()) {
            requests.add(() -> accept(client, job, null, null));
        }

        List<HttpResponse<String>> answers = together(requests);

        assertThat(answers).extracting(HttpResponse::statusCode).containsOnly(200, 201)
                .filteredOn(status -> status == 201).hasSize(1);
        assertThat(answers).extracting(HttpResponse::body).containsOnly(answers.getFirst().body());
        assertThat(count("enrollments")).isOne();
        assertThat(count("node_progress")).isEqualTo(10);
    }

    @Test
    void aFailureInTheMiddleLeavesNothingAndCanBeTriedAgain() throws Exception {
        UUID job = preview("bob", NO_WISHES);
        for (String broken : List.of("node_progress ADD CONSTRAINT test_refuses CHECK (state <> 'LOCKED')",
                "generation_jobs ADD CONSTRAINT test_refuses CHECK (enrollment_id IS NULL)")) {
            jdbc.sql("ALTER TABLE " + broken).update();
            try {
                assertError(accept(bob, job, null, null), 500, "INTERNAL_ERROR");
            } finally {
                jdbc.sql("ALTER TABLE " + broken.split(" ")[0] + " DROP CONSTRAINT test_refuses").update();
            }
            assertStillOpen(job);
        }

        assertThat(accept(bob, job, null, null).statusCode()).isEqualTo(201);
        assertThat(count("enrollments")).isOne();
    }

    /** Weeks later, with the run given up and the roadmap gone, under another policy, and with a date that has passed. */
    @Test
    void aRepeatGetsTheSameQuestWhateverHasHappenedSince() throws Exception {
        UUID job = preview("bob", NO_WISHES);
        String first = accept(bob, job, null, null).body();
        String enrollment = body(bob.get("/api/jobs/" + job)).get("enrollmentId").asText();
        String roadmap = body(bob.get("/api/enrollments/" + enrollment)).get("roadmapId").asText();
        assertThat(bob.patch("/api/enrollments/" + enrollment, Map.of("status", "ABANDONED")).statusCode())
                .isEqualTo(200);
        assertThat(bob.delete("/api/roadmaps/" + roadmap).statusCode()).isEqualTo(204);
        jdbc.sql("UPDATE generation_jobs SET preview_expires_at = now() - interval '9 days', safety_version = 'old'")
                .update();

        HttpResponse<String> repeat = accept(bob, job, 5, TODAY.minusDays(2));

        assertThat(repeat.statusCode()).isEqualTo(200);
        assertThat(repeat.body()).isEqualTo(first);
        assertThat(count("enrollments")).isOne();
        assertThat(jdbc.sql("SELECT status FROM enrollments").query(String.class).single()).isEqualTo("ABANDONED");
    }

    @ParameterizedTest
    @CsvSource({"safety_version = 'safety-v0-older', OUTDATED", "preview_expires_at = now(), EXPIRED"})
    void aPlanThatIsNoLongerOfferedIsNotStarted(String change, String state) throws Exception {
        UUID job = preview("bob", NO_WISHES);
        jdbc.sql("UPDATE generation_jobs SET " + change).update();

        JsonNode error = assertError(accept(bob, job, null, null), 409, "PREVIEW_UNAVAILABLE");

        assertThat(error.at("/details/state").asText()).isEqualTo(state);
        assertThat(count("enrollments")).isZero();
        assertThat(count("roadmaps WHERE preview")).isOne();
    }

    @ParameterizedTest
    @ValueSource(strings = {"REPLAN", "EXPAND"})
    void anotherKindOfJobDoesNotStartAQuest(String kind) throws Exception {
        UUID job = preview("bob", NO_WISHES);
        jdbc.sql("UPDATE generation_jobs SET kind = ?").param(kind).update();

        assertError(accept(bob, job, null, null), 409, "PREVIEW_UNAVAILABLE");

        assertThat(count("enrollments")).isZero();
    }

    @Test
    void aJobWithoutAPlanCannotBeAccepted() throws Exception {
        UUID job = queue(id("bob"), request("Learn Rust", null));

        JsonNode error = assertError(accept(bob, job, null, null), 409, "PREVIEW_UNAVAILABLE");

        assertThat(error.at("/details/state").asText()).isEqualTo("NONE");
    }

    @Test
    void anotherUserGetsWhatAMissingJobGetsBeforeAndAfter() throws Exception {
        UUID job = preview("bob", NO_WISHES);
        ApiClient eve = signIn("eve");

        HttpResponse<String> theirs = accept(eve, job, null, null);
        assertError(theirs, 404, "NOT_FOUND");
        assertThat(accept(eve, UUID.randomUUID(), null, null).body()).isEqualTo(theirs.body());
        assertStillOpen(job);
        assertError(eve.send("POST", "/api/jobs/" + job + "/accept", Map.of(), Map.of()), 403, "FORBIDDEN");
        accept(bob, job, null, null);

        assertThat(accept(eve, job, null, null).body()).isEqualTo(theirs.body());
        assertThat(count("enrollments")).isOne();
    }

    /** The words stay on the quest and come back with a second start, whatever policy is in force by then. */
    @Test
    void aPlanAboutHealthKeepsItsNoticeOnEveryRun() throws Exception {
        model.will(Findings.replies(Findings.of("YES", List.of()), Drafts.valid().toString(), Findings.CLEAR));
        UUID job = preview("bob", NO_WISHES);

        String enrollment = body(accept(bob, job, null, null)).get("enrollmentId").asText();
        jdbc.sql("UPDATE generation_jobs SET safety_version = 'safety-v0-older'").update();

        JsonNode quest = body(bob.get("/api/enrollments/" + enrollment));
        assertThat(quest.get("healthNotice").asText()).isEqualTo(SafetyFixtures.PROFESSIONAL);
        assertThat(bob.get("/api/enrollments").body()).contains(SafetyFixtures.PROFESSIONAL);
        bob.patch("/api/enrollments/" + enrollment, Map.of("status", "ABANDONED"));
        HttpResponse<String> second = bob.post("/api/roadmaps/" + quest.get("roadmapId").asText() + "/enroll",
                Map.of("versionId", quest.get("versionId").asText(), "startingLevel", "BEGINNER",
                        "confirmedNodeKeys", List.of()));
        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(body(second).get("healthNotice").asText()).isEqualTo(SafetyFixtures.PROFESSIONAL);
        assertThat(body(second).get("planSource").asText()).as("and still says where it is from")
                .isEqualTo("GENERATED");
    }

    @Test
    void anEditedPlanIsTheUsersOwnWhenItIsStartedAgain() throws Exception {
        UUID job = preview("bob", NO_WISHES);
        String enrollment = body(accept(bob, job, null, null)).get("enrollmentId").asText();
        JsonNode quest = body(bob.get("/api/enrollments/" + enrollment));
        String roadmap = "/api/roadmaps/" + quest.get("roadmapId").asText();
        bob.patch("/api/enrollments/" + enrollment, Map.of("status", "ABANDONED"));
        String edited = body(bob.put(roadmap + "/draft", Map.of("baseVersionId", quest.get("versionId").asText(),
                "nodes", List.of(Map.of("key", "new:a", "title", "Mine", "tier", 1, "estimatedMinutes", 30,
                        "requiredGoal", true, "checklist", List.of(), "resources", List.of())),
                "edges", List.of()))).at("/version/id").asText();

        JsonNode second = body(bob.post(roadmap + "/enroll", Map.of("versionId", edited, "startingLevel", "BEGINNER",
                "confirmedNodeKeys", List.of())));

        assertThat(second.get("planSource").asText()).isEqualTo("MANUAL");
    }

    /** Both take the user's row, one after a job and the other before an enrollment. */
    @RepeatedTest(10)
    void acceptingWhileAStepIsCompletedDoesNotDeadlock() throws Exception {
        UUID one = preview("bob", NO_WISHES);
        String running = body(accept(bob, one, null, null)).get("enrollmentId").asText();
        String node = "";
        for (JsonNode each : body(bob.get("/api/enrollments/" + running)).get("nodes")) {
            node = each.get("state").asText().equals("AVAILABLE") ? each.get("key").asText() : node;
        }
        String path = "/api/enrollments/" + running + "/nodes/" + node;
        assertThat(bob.post(path + "/start", null).statusCode()).isEqualTo(200);
        UUID two = preview("bob", NO_WISHES);
        ApiClient first = again(bob);
        ApiClient second = again(bob);

        List<Integer> statuses = together(List.of(() -> accept(first, two, null, null).statusCode(),
                () -> second.post(path + "/complete", null).statusCode()));

        assertThat(statuses).containsExactly(201, 200);
        assertThat(count("enrollments")).isEqualTo(2);
        assertThat(count("xp_ledger WHERE reason = 'NODE'")).isOne();
    }

    private void assertStillOpen(UUID job) {
        assertThat(job(job)).containsEntry("preview_state", "OPEN").containsEntry("enrollment_id", null);
        assertThat(count("roadmaps WHERE preview")).isOne();
        assertThat(count("enrollments")).isZero();
        assertThat(count("node_progress")).isZero();
    }

    private static HttpResponse<String> accept(ApiClient client, UUID job, Integer dailyMinutes, LocalDate target)
            throws Exception {
        Map<String, Object> schedule = new HashMap<>();
        schedule.put("dailyMinutes", dailyMinutes);
        schedule.put("targetDate", target == null ? null : target.toString());
        return client.post("/api/jobs/" + job + "/accept", schedule);
    }
}
