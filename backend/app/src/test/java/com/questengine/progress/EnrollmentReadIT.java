package com.questengine.progress;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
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

/** GET /api/enrollments and /api/enrollments/{id}. */
class EnrollmentReadIT extends EnrollmentApiTest {

    @Test
    void anEnrollmentIsReadWithItsNodeStatesResourcesAndPace() throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = curated();
        JsonNode detail = detail(ann, roadmap);
        Map<String, Object> body = body(detail, "INTERMEDIATE");
        body.put("confirmedNodeKeys", List.of(key(detail, 0)));
        String id = start(ann, roadmap, body);

        JsonNode read = read(ann, id);

        assertThat(read.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "roadmapId", "versionId",
                "status", "planSource", "startingLevel", "targetDate", "dailyMinutes", "freeOnly", "language",
                "progressRevision", "startedAt", "title", "versionNo", "pace", "nodes", "edges");
        assertThat(read.get("title")).isEqualTo(detail.get("title"));
        assertThat(read.get("versionNo").asInt()).isEqualTo(1);
        assertThat(read.at("/nodes/0/key").asText()).isEqualTo(key(detail, 0));
        assertThat(read.at("/nodes/0/state").asText()).isEqualTo("CREDITED");
        assertThat(read.at("/nodes/1/state").asText()).isEqualTo("AVAILABLE");
        assertThat(read.at("/nodes/1/resourceFit").asText()).isEqualTo("FITS");
        assertThat(read.at("/nodes/1/resources")).hasSize(1);
        assertThat(read.at("/edges")).isEqualTo(detail.at("/latestVersion/edges"));
        // Only the goal is left: 30 minutes, done today.
        assertThat(read.at("/pace/requiredMinutes").asInt()).isEqualTo(30);
        assertThat(read.at("/pace/finishDate").asText()).isEqualTo(LocalDate.now(ZoneId.of("UTC")).toString());
        assertThat(read.at("/pace/availableMinutes").isNull()).isTrue();
        assertThat(read.at("/pace/schedule")).hasSize(1);
    }

    @Test
    void thePaceUsesTheLowerDailyMinutesAndNoNodeIsDroppedForItsResources() throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = curated();
        Map<String, Object> body = body(detail(ann, roadmap), "BEGINNER");
        LocalDate today = LocalDate.now(ZoneId.of("UTC"));
        body.putAll(Map.of("dailyMinutes", 120, "targetDate", today.toString(), "language", "fr"));
        String id = start(ann, roadmap, body);
        jdbc.sql("UPDATE users SET daily_budget_minutes = 20").update();

        JsonNode read = read(ann, id);

        assertThat(read.at("/pace/dailyMinutes").asInt()).isEqualTo(20);
        assertThat(read.at("/pace/shortfallMinutes").asInt()).isEqualTo(40);
        assertThat(read.at("/pace/earliestDate").asText()).isEqualTo(today.plusDays(2).toString());
        assertThat(read.get("nodes")).hasSize(2);
        for (JsonNode node : read.get("nodes")) {
            assertThat(node.get("resourceFit").asText()).isEqualTo("NONE_FIT");
            assertThat(node.get("resources")).isEmpty();
        }
    }

    @Test
    void thePinnedVersionIsStillReadAfterAnEditAndADelete() throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = manual(ann);
        JsonNode detail = detail(ann, roadmap);
        String id = start(ann, roadmap, body(detail, "BEGINNER"));
        save(ann, roadmap, detail.get("latestVersionId").asText());
        assertThat(ann.delete("/api/roadmaps/" + roadmap).statusCode()).isEqualTo(204);

        JsonNode read = read(ann, id);

        assertThat(read.get("versionId")).isEqualTo(detail.get("latestVersionId"));
        assertThat(read.get("versionNo").asInt()).isEqualTo(1);
        assertThat(read.get("title").asText()).isEqualTo("Mine");
        assertThat(read.at("/nodes/0/resourceFit").asText()).isEqualTo("NONE_LISTED");
        assertThat(ApiClient.body(ann.get("/api/enrollments")).at("/enrollments/0/title").asText())
                .isEqualTo("Mine");
    }

    @Test
    void aRetiredCatalogRoadmapStaysReadableThroughTheEnrollment() throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = curated();
        String id = start(ann, roadmap, body(detail(ann, roadmap), "BEGINNER"));
        jdbc.sql("UPDATE catalog_entries SET active = false").update();

        assertThat(read(ann, id).get("nodes")).hasSize(2);
    }

    @Test
    void onlyYourOwnEnrollmentsAreListedAndRead() throws Exception {
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");
        UUID roadmap = curated();
        String id = start(ann, roadmap, body(detail(ann, roadmap), "BEGINNER"));

        HttpResponse<String> theirs = bob.get("/api/enrollments/" + id);
        assertError(theirs, 404, "NOT_FOUND");
        assertThat(bob.get("/api/enrollments/" + UUID.randomUUID()).body()).isEqualTo(theirs.body());
        assertThat(ApiClient.body(bob.get("/api/enrollments")).get("enrollments")).isEmpty();
        assertError(new ApiClient(port).get("/api/enrollments"), 401, "UNAUTHORIZED");
        assertError(new ApiClient(port).get("/api/enrollments/" + id), 401, "UNAUTHORIZED");
    }

    @Test
    void theListIsPagedNewestFirst() throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = curated();
        String newest = start(ann, roadmap, body(detail(ann, roadmap), "BEGINNER"));
        jdbc.sql("""
                INSERT INTO enrollments (user_id, roadmap_id, version_id, status, plan_source, starting_level,
                        daily_minutes, started_at)
                SELECT user_id, roadmap_id, version_id, 'ABANDONED', plan_source, starting_level, daily_minutes,
                        started_at - n * interval '1 minute'
                FROM enrollments, generate_series(1, ?) n""")
                .param(EnrollmentService.PAGE_SIZE)
                .update();

        JsonNode first = ApiClient.body(ann.get("/api/enrollments"));
        JsonNode second = ApiClient.body(ann.get("/api/enrollments?page=1"));

        assertThat(first.get("enrollments")).hasSize(EnrollmentService.PAGE_SIZE);
        assertThat(first.at("/enrollments/0/id").asText()).isEqualTo(newest);
        assertThat(first.get("hasMore").asBoolean()).isTrue();
        assertThat(second.get("enrollments")).hasSize(1);
        assertThat(second.get("hasMore").asBoolean()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"?page=-1", "?page=100001", "?page=one", "/not-an-id"})
    void aBadRequestIsRefused(String suffix) throws Exception {
        HttpResponse<String> response = signIn("ann").get("/api/enrollments" + suffix);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
    }

    private static String start(ApiClient client, UUID roadmap, Object body) throws Exception {
        HttpResponse<String> response = enroll(client, roadmap, body);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return ApiClient.body(response).get("id").asText();
    }

    private static JsonNode read(ApiClient client, String id) throws Exception {
        HttpResponse<String> response = client.get("/api/enrollments/" + id);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return ApiClient.body(response);
    }
}
