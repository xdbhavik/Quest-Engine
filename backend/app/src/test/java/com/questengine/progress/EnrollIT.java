package com.questengine.progress;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** POST /api/roadmaps/{id}/enroll over HTTP against real PostgreSQL. */
class EnrollIT extends EnrollmentApiTest {

    @Test
    void enrollingInACuratedRoadmapPinsItsVersionWithoutCopyingIt() throws Exception {
        UUID roadmap = curated();
        ApiClient ann = signIn("ann");
        JsonNode detail = detail(ann, roadmap);
        assertThat(detail.get("placement")).hasSize(1);
        assertThat(detail.at("/placement/0/nodeKey")).isEqualTo(detail.at("/latestVersion/nodes/0/key"));
        assertThat(detail.at("/placement/0/from").asText()).isEqualTo("INTERMEDIATE");
        assertThat(detail.at("/placement/0/question").asText()).isEqualTo("Have you done the first step?");

        HttpResponse<String> response = enroll(ann, roadmap, body(detail, "BEGINNER"));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        JsonNode created = ApiClient.body(response);
        assertThat(created.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "roadmapId", "versionId",
                "status", "planSource", "startingLevel", "targetDate", "dailyMinutes", "freeOnly", "language",
                "progressRevision", "startedAt", "healthNotice");
        assertThat(created.get("versionId")).isEqualTo(detail.get("latestVersionId"));
        assertThat(created.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(created.get("planSource").asText()).isEqualTo("CURATED");
        assertThat(created.get("dailyMinutes").asInt()).isEqualTo(60);
        assertThat(created.get("progressRevision").asLong()).isZero();
        assertThat(created.get("targetDate").isNull()).isTrue();
        assertThat(states()).containsExactlyInAnyOrder("first AVAILABLE", "last LOCKED");
        assertThat(count("roadmaps")).isEqualTo(1);
        assertThat(count("roadmap_versions")).isEqualTo(1);
        assertThat(count("placement_credits")).isZero();
    }

    @Test
    void aConfirmedPrerequisiteIsCreditedFirstAndEarnsNothing() throws Exception {
        UUID roadmap = curated();
        ApiClient ann = signIn("ann");
        JsonNode detail = detail(ann, roadmap);
        Map<String, Object> body = body(detail, "INTERMEDIATE");
        body.put("confirmedNodeKeys", List.of(key(detail, 0), key(detail, 0)));

        assertThat(enroll(ann, roadmap, body).statusCode()).isEqualTo(201);

        assertThat(states()).containsExactly("last AVAILABLE");
        assertThat(count("placement_credits")).isEqualTo(1);
        Map<String, Object> user = jdbc.sql("SELECT * FROM users WHERE username = 'ann'").query().singleRow();
        assertThat(user).containsEntry("total_xp", 0L).containsEntry("current_streak", 0)
                .containsEntry("last_active_date", null);
    }

    @Test
    void theLearnersChoicesAreStored() throws Exception {
        UUID roadmap = curated();
        ApiClient ann = signIn("ann");
        String target = LocalDate.now(ZoneId.of("UTC")).plusDays(30).toString();
        Map<String, Object> body = body(detail(ann, roadmap), "ADVANCED");
        body.putAll(Map.of("dailyMinutes", 25, "targetDate", target, "freeOnly", true, "language", "en-GB"));

        JsonNode created = ApiClient.body(enroll(ann, roadmap, body));

        assertThat(created.get("startingLevel").asText()).isEqualTo("ADVANCED");
        assertThat(created.get("dailyMinutes").asInt()).isEqualTo(25);
        assertThat(created.get("targetDate").asText()).isEqualTo(target);
        assertThat(created.get("freeOnly").asBoolean()).isTrue();
        assertThat(created.get("language").asText()).isEqualTo("en-GB");
    }

    @Test
    void anOwnRoadmapIsAManualPlanWithNothingToCredit() throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = manual(ann);
        JsonNode detail = detail(ann, roadmap);
        assertThat(detail.get("placement")).isEmpty();
        Map<String, Object> claimed = body(detail, "ADVANCED");
        claimed.put("confirmedNodeKeys", List.of(key(detail, 0)));
        assertError(enroll(ann, roadmap, claimed), 400, "VALIDATION_FAILED");

        HttpResponse<String> response = enroll(ann, roadmap, body(detail, "ADVANCED"));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        assertThat(ApiClient.body(response).get("planSource").asText()).isEqualTo("MANUAL");
    }

    @Test
    void twoLearnersEnrollOnTheSameVersionEachWithTheirOwnProgress() throws Exception {
        UUID roadmap = curated();
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");
        JsonNode detail = detail(ann, roadmap);
        Map<String, Object> placed = body(detail, "ADVANCED");
        placed.put("confirmedNodeKeys", List.of(key(detail, 0)));

        assertThat(enroll(ann, roadmap, placed).statusCode()).isEqualTo(201);
        assertThat(enroll(bob, roadmap, body(detail, "BEGINNER")).statusCode()).isEqualTo(201);

        assertThat(count("enrollments")).isEqualTo(2);
        assertThat(count("node_progress")).isEqualTo(3);
        assertThat(count("placement_credits")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"LEVEL", "UNKNOWN", "GOAL"})
    void aConfirmationThePlacementRulesDoNotAllowWritesNothing(String mistake) throws Exception {
        UUID roadmap = curated();
        ApiClient ann = signIn("ann");
        JsonNode detail = detail(ann, roadmap);
        Map<String, Object> body = body(detail, mistake.equals("LEVEL") ? "BEGINNER" : "ADVANCED");
        body.put("confirmedNodeKeys", switch (mistake) {
            case "UNKNOWN" -> List.of(UUID.randomUUID().toString());
            case "GOAL" -> List.of(key(detail, 0), key(detail, 1));
            default -> List.of(key(detail, 0));
        });

        JsonNode error = assertError(enroll(ann, roadmap, body), 400, "VALIDATION_FAILED");

        assertThat(error.at("/details/fields/0/field").asText()).isEqualTo("confirmedNodeKeys");
        nothingWritten();
    }

    @Test
    void theTargetDateIsJudgedByTheLearnersOwnDate() throws Exception {
        UUID roadmap = curated();
        ApiClient ann = signIn("ann");
        JsonNode detail = detail(ann, roadmap);
        // Always a day or two apart.
        ZoneId ahead = ZoneId.of("Pacific/Kiritimati");
        ZoneId behind = ZoneId.of("Pacific/Pago_Pago");
        jdbc.sql("UPDATE users SET timezone = ? WHERE username = 'ann'").param(ahead.getId()).update();
        Map<String, Object> body = body(detail, "BEGINNER");

        for (LocalDate refused : List.of(LocalDate.now(behind), LocalDate.now(ahead).plusYears(10).plusDays(1))) {
            body.put("targetDate", refused.toString());
            JsonNode error = assertError(enroll(ann, roadmap, body), 400, "VALIDATION_FAILED");
            assertThat(error.at("/details/fields/0/field").asText()).isEqualTo("targetDate");
        }
        nothingWritten();

        body.put("targetDate", LocalDate.now(ahead).toString());
        assertThat(enroll(ann, roadmap, body).statusCode()).isEqualTo(201);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"versionId\":null", "\"startingLevel\":null", "\"startingLevel\":\"EXPERT\"",
            "\"startingLevel\":0", "\"confirmedNodeKeys\":null", "\"confirmedNodeKeys\":[null]",
            "\"confirmedNodeKeys\":[\"nope\"]", "\"dailyMinutes\":0", "\"dailyMinutes\":1441",
            "\"dailyMinutes\":\"30\"", "\"targetDate\":\"2030-13-01\"", "\"language\":\"\"",
            "\"language\":\"english please\"", "\"userId\":null"})
    void aBadBodyIsRefused(String field) throws Exception {
        UUID roadmap = curated();
        ApiClient ann = signIn("ann");
        Map<String, Object> body = body(detail(ann, roadmap), "BEGINNER");
        String name = field.substring(1, field.indexOf('"', 1));
        body.remove(name);
        String json = new ObjectMapper().writeValueAsString(body);

        HttpResponse<String> response =
                ann.post("/api/roadmaps/" + roadmap + "/enroll", json.substring(0, json.length() - 1) + "," + field
                        + "}");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        nothingWritten();
    }

    @Test
    void onlyOwnAndCatalogRoadmapsCanBeEnrolledIn() throws Exception {
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");
        UUID hers = manual(ann);
        Map<String, Object> body = body(detail(ann, hers), "BEGINNER");
        HttpResponse<String> missing = enroll(bob, UUID.randomUUID(), body);
        assertError(missing, 404, "NOT_FOUND");

        HttpResponse<String> theirs = enroll(bob, hers, body);
        assertError(theirs, 404, "NOT_FOUND");
        assertThat(theirs.body()).isEqualTo(missing.body());

        assertThat(ann.delete("/api/roadmaps/" + hers).statusCode()).isEqualTo(204);
        assertError(enroll(ann, hers, body), 404, "NOT_FOUND");

        UUID retired = curated();
        Map<String, Object> curatedBody = body(detail(ann, retired), "BEGINNER");
        jdbc.sql("UPDATE catalog_entries SET active = false").update();
        assertError(enroll(ann, retired, curatedBody), 404, "NOT_FOUND");
        nothingWritten();
    }

    @Test
    void aLoginAndTheCsrfTokenAreNeeded() throws Exception {
        UUID roadmap = curated();
        ApiClient ann = signIn("ann");
        Map<String, Object> body = body(detail(ann, roadmap), "BEGINNER");

        assertError(enroll(new ApiClient(port), roadmap, body), 401, "UNAUTHORIZED");
        assertError(ann.send("POST", "/api/roadmaps/" + roadmap + "/enroll", body, Map.of()), 403, "FORBIDDEN");
        nothingWritten();
    }

    @Test
    void aRoadmapWithoutASavedVersionCannotBeEnrolledIn() throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = create(ann);

        assertError(enroll(ann, roadmap, Map.of("versionId", UUID.randomUUID(), "startingLevel", "BEGINNER",
                "confirmedNodeKeys", List.of())), 409, "CONFLICT");
        nothingWritten();
    }

    @Test
    void aStaleVersionIsRefusedAndTheLatestNamed() throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = manual(ann);
        Map<String, Object> stale = body(detail(ann, roadmap), "BEGINNER");
        save(ann, roadmap, (String) stale.get("versionId"));

        JsonNode error = assertError(enroll(ann, roadmap, stale), 409, "CONFLICT");

        assertThat(error.at("/details/latestVersionId")).isEqualTo(detail(ann, roadmap).get("latestVersionId"));
        nothingWritten();
    }

    @Test
    void aSecondLiveEnrollmentIsRefusedUntilTheFirstIsAbandoned() throws Exception {
        UUID roadmap = curated();
        ApiClient ann = signIn("ann");
        Map<String, Object> body = body(detail(ann, roadmap), "BEGINNER");
        String first = ApiClient.body(enroll(ann, roadmap, body)).get("id").asText();

        JsonNode error = assertError(enroll(ann, roadmap, body), 409, "CONFLICT");
        assertThat(error.at("/details/enrollmentId").asText()).isEqualTo(first);
        assertThat(count("enrollments")).isEqualTo(1);
        assertThat(count("node_progress")).isEqualTo(2);

        jdbc.sql("UPDATE enrollments SET status = 'ABANDONED'").update();
        assertThat(enroll(ann, roadmap, body).statusCode()).isEqualTo(201);
    }

    @Test
    void aFailureWhileWritingLeavesNothingBehind() throws Exception {
        UUID roadmap = curated();
        ApiClient ann = signIn("ann");
        JsonNode detail = detail(ann, roadmap);
        Map<String, Object> body = body(detail, "ADVANCED");
        body.put("confirmedNodeKeys", List.of(key(detail, 0)));
        jdbc.sql("CREATE FUNCTION fail_progress() RETURNS trigger LANGUAGE plpgsql AS "
                + "$$ BEGIN RAISE EXCEPTION 'made to fail'; END $$").update();
        try {
            jdbc.sql("CREATE TRIGGER fail_progress BEFORE INSERT ON node_progress "
                    + "FOR EACH ROW EXECUTE FUNCTION fail_progress()").update();

            assertError(enroll(ann, roadmap, body), 500, "INTERNAL_ERROR");
        } finally {
            jdbc.sql("DROP FUNCTION fail_progress() CASCADE").update();
        }
        nothingWritten();
    }

    @Test
    void twoEnrollmentsAtOnceMakeOne() throws Exception {
        UUID roadmap = curated();
        ApiClient ann = signIn("ann");
        Map<String, Object> body = body(detail(ann, roadmap), "BEGINNER");

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> enroll(ann, roadmap, body), () -> enroll(ann, roadmap, body));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(201, 409);
        boolean firstWon = answers.getFirst().statusCode() == 201;
        JsonNode created = ApiClient.body(answers.get(firstWon ? 0 : 1));
        JsonNode refused = ApiClient.body(answers.get(firstWon ? 1 : 0));
        assertThat(refused.at("/details/enrollmentId")).isEqualTo(created.get("id"));
        assertThat(count("enrollments")).isEqualTo(1);
        assertThat(count("node_progress")).isEqualTo(2);
    }

    @Test
    void anEnrollmentWaitingForADeleteFindsNothing() throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = manual(ann);
        Map<String, Object> body = body(detail(ann, roadmap), "BEGINNER");

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM roadmaps FOR UPDATE",
                "UPDATE roadmaps SET deleted_at = now()", () -> enroll(ann, roadmap, body));

        assertError(answers.getFirst(), 404, "NOT_FOUND");
        nothingWritten();
    }

    @Test
    void anEnrollmentWaitingForANewVersionIsToldItIsStale() throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = manual(ann);
        Map<String, Object> body = body(detail(ann, roadmap), "BEGINNER");
        UUID next = jdbc.sql("INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) "
                + "VALUES (?, 2, 'USER') RETURNING id").param(roadmap).query(UUID.class).single();

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM roadmaps FOR UPDATE",
                "UPDATE roadmaps SET latest_version_id = '" + next + "'", () -> enroll(ann, roadmap, body));

        assertError(answers.getFirst(), 409, "CONFLICT");
        nothingWritten();
    }
}
