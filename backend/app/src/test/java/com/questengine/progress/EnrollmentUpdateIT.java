package com.questengine.progress;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** PATCH /api/enrollments/{id}: a change of schedule, and abandoning. */
class EnrollmentUpdateIT extends EnrollmentApiTest {

    private final LocalDate today = LocalDate.now(ZoneId.of("UTC"));

    @Test
    void aNewScheduleIsPacedByTheSameRulesAndRaisesTheRevision() throws Exception {
        ApiClient ann = signIn("ann");
        String id = enrolled(ann);

        JsonNode changed = changed(ann, id, Map.of("dailyMinutes", 20, "targetDate", today.toString()));

        assertThat(changed.get("progressRevision").asLong()).isEqualTo(1);
        assertThat(changed.get("dailyMinutes").asInt()).isEqualTo(20);
        JsonNode pace = read(ann, id).get("pace");
        assertThat(pace.get("shortfallMinutes").asInt()).isEqualTo(40);
        assertThat(pace.get("earliestDate").asText()).isEqualTo(today.plusDays(2).toString());
        assertThat(read(ann, id).get("pace")).isEqualTo(pace);

        JsonNode cleared = changed(ann, id, Map.of("clearTargetDate", true));
        assertThat(cleared.get("targetDate").isNull()).isTrue();
        assertThat(cleared.get("progressRevision").asLong()).isEqualTo(2);
        assertThat(count("node_progress")).isEqualTo(2);
    }

    @Test
    void aChangeThatChangesNothingKeepsTheRevision() throws Exception {
        ApiClient ann = signIn("ann");
        String id = enrolled(ann);
        changed(ann, id, Map.of("targetDate", today.toString()));
        // The date has since passed: naming the stored date again is still no change.
        jdbc.sql("UPDATE enrollments SET target_date = target_date - 1").update();

        for (Map<String, Object> same : List.<Map<String, Object>>of(Map.of(), Map.of("dailyMinutes", 60),
                Map.of("targetDate", today.minusDays(1).toString()), Map.of("clearTargetDate", false))) {
            assertThat(changed(ann, id, same).get("progressRevision").asLong()).as(same.toString()).isEqualTo(1);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"dailyMinutes\":0}", "{\"dailyMinutes\":1441}", "{\"dailyMinutes\":\"30\"}",
            "{\"targetDate\":\"2000-01-01\"}", "{\"targetDate\":\"2200-01-01\"}", "{\"status\":\"PAUSED\"}",
            "{\"status\":\"COMPLETED\"}", "{\"status\":\"ACTIVE\"}", "{\"freeOnly\":true}",
            "{\"clearTargetDate\":true,\"targetDate\":\"2030-01-01\"}"})
    void aBadChangeWritesNothing(String body) throws Exception {
        ApiClient ann = signIn("ann");
        String id = enrolled(ann);

        HttpResponse<String> response = change(ann, id, new ObjectMapper().readTree(body));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        assertThat(read(ann, id).get("progressRevision").asLong()).isZero();
        assertThat(read(ann, id).get("status").asText()).isEqualTo("ACTIVE");
    }

    @Test
    void anAbandonedEnrollmentCannotBeChanged() throws Exception {
        ApiClient ann = signIn("ann");
        String id = enrolled(ann);

        JsonNode abandoned = changed(ann, id, Map.of("status", "ABANDONED"));

        assertThat(abandoned.get("status").asText()).isEqualTo("ABANDONED");
        assertThat(abandoned.get("progressRevision").asLong()).isEqualTo(1);
        for (Map<String, Object> again : List.<Map<String, Object>>of(Map.of("status", "ABANDONED"),
                Map.of("dailyMinutes", 5))) {
            JsonNode error = assertError(change(ann, id, again), 409, "CONFLICT");
            assertThat(error.at("/details/status").asText()).isEqualTo("ABANDONED");
        }
        assertThat(read(ann, id).get("progressRevision").asLong()).isEqualTo(1);
    }

    @Test
    void onlyTheOwnerWithACsrfTokenCanChangeIt() throws Exception {
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");
        String id = enrolled(ann);
        Map<String, Object> change = Map.of("status", "ABANDONED");

        assertError(change(bob, id, change), 404, "NOT_FOUND");
        assertError(change(ann, UUID.randomUUID().toString(), change), 404, "NOT_FOUND");
        assertError(change(new ApiClient(port), id, change), 401, "UNAUTHORIZED");
        assertError(ann.send("PATCH", "/api/enrollments/" + id, change, Map.of()), 403, "FORBIDDEN");
        assertThat(read(ann, id).get("status").asText()).isEqualTo("ACTIVE");
    }

    @Test
    void theSameChangeSentTwiceAtOnceRaisesTheRevisionOnce() throws Exception {
        ApiClient ann = signIn("ann");
        String id = enrolled(ann);
        Map<String, Object> change = Map.of("dailyMinutes", 15);

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> change(ann, id, change), () -> change(ann, id, change));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(200, 200);
        assertThat(read(ann, id).get("progressRevision").asLong()).isEqualTo(1);
    }

    @Test
    void twoDifferentChangesAtOnceBothLand() throws Exception {
        ApiClient ann = signIn("ann");
        String id = enrolled(ann);

        whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> change(ann, id, Map.of("dailyMinutes", 15)),
                () -> change(ann, id, Map.of("targetDate", today.toString())));

        JsonNode read = read(ann, id);
        assertThat(read.get("dailyMinutes").asInt()).isEqualTo(15);
        assertThat(read.get("targetDate").asText()).isEqualTo(today.toString());
        assertThat(read.get("progressRevision").asLong()).isEqualTo(2);
    }

    @Test
    void aChangeWaitingForAnEndedEnrollmentIsRefused() throws Exception {
        ApiClient ann = signIn("ann");
        String id = enrolled(ann);

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM enrollments FOR UPDATE",
                "UPDATE enrollments SET status = 'ABANDONED'", () -> change(ann, id, Map.of("dailyMinutes", 15)));

        assertError(answers.getFirst(), 409, "CONFLICT");
        assertThat(read(ann, id).get("dailyMinutes").asInt()).isEqualTo(60);
    }

    private String enrolled(ApiClient client) throws Exception {
        UUID roadmap = curated();
        return start(client, roadmap, body(detail(client, roadmap), "BEGINNER"));
    }

    private static HttpResponse<String> change(ApiClient client, String id, Object body) throws Exception {
        return client.patch("/api/enrollments/" + id, body);
    }

    private static JsonNode changed(ApiClient client, String id, Object body) throws Exception {
        HttpResponse<String> response = change(client, id, body);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return ApiClient.body(response);
    }
}
