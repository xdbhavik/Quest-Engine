package com.questengine.blueprint;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Create, read, change and delete over HTTP, and who may do each. */
class RoadmapIT extends RoadmapApiTest {

    @Test
    void aNewRoadmapIsPrivateAndHasNoVersion() throws Exception {
        ApiClient ann = signIn("ann");

        HttpResponse<String> response =
                ann.post("/api/roadmaps", Map.of("title", "Learn C++", "goalText", "Write a game"));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        JsonNode created = ApiClient.body(response);
        assertThat(created.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "title", "goalText",
                "visibility", "latestVersionId", "latestVersionNo", "createdAt", "updatedAt");
        assertThat(created.get("title").asText()).isEqualTo("Learn C++");
        assertThat(created.get("goalText").asText()).isEqualTo("Write a game");
        assertThat(created.get("visibility").asText()).isEqualTo("PRIVATE");
        assertThat(created.get("latestVersionId").isNull()).isTrue();
        assertThat(count("roadmap_versions")).isZero();

        HttpResponse<String> read = ann.get("/api/roadmaps/" + created.get("id").asText());
        assertThat(read.statusCode()).as(read.body()).isEqualTo(200);
        JsonNode detail = ApiClient.body(read);
        assertThat(detail.get("latestVersion").isNull()).isTrue();
        assertThat(detail.get("title").asText()).isEqualTo("Learn C++");
        assertThat(detail.get("id")).isEqualTo(created.get("id"));
    }

    @Test
    void textIsCleanedAndMarkupKeptAsWritten() throws Exception {
        ApiClient ann = signIn("ann");

        JsonNode created = ApiClient.body(ann.post("/api/roadmaps", Map.of(
                "title", " <script>alert(1)</script>\u0000\u202E ",
                "goalText", "<img src=x onerror=alert(1)>\nvector<int>\u0007")));

        assertThat(created.get("title").asText()).isEqualTo("<script>alert(1)</script>");
        assertThat(created.get("goalText").asText()).isEqualTo("<img src=x onerror=alert(1)>\nvector<int>");
        assertThat(roadmapRow(created.get("id").asText())).containsEntry("title", "<script>alert(1)</script>");
    }

    @Test
    void theLengthLimitsApply() throws Exception {
        ApiClient ann = signIn("ann");

        assertThat(ann.post("/api/roadmaps", Map.of("title", "a".repeat(120), "goalText", "b".repeat(2000)))
                .statusCode()).isEqualTo(201);
        assertError(ann.post("/api/roadmaps", Map.of("title", "a".repeat(121))), 400, "VALIDATION_FAILED");
        assertError(ann.post("/api/roadmaps", Map.of("title", "a", "goalText", "b".repeat(2001))), 400,
                "VALIDATION_FAILED");
        assertThat(count("roadmaps")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"title\":null}", "{\"title\":\"\"}", "{\"title\":\"   \"}",
            "{\"title\":\"\\u0000\\u202e\"}"})
    void aRoadmapNeedsATitle(String body) throws Exception {
        ApiClient ann = signIn("ann");

        assertError(ann.post("/api/roadmaps", body), 400, "VALIDATION_FAILED");
        assertThat(count("roadmaps")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"title\":\"a\",\"visibility\":\"PUBLIC\"}", "{\"title\":\"a\",\"ownerId\":null}",
            "{\"title\":5}", "[]", "{\"title\":"})
    void unknownFieldsAndVisibilityAreRefused(String body) throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);

        assertError(ann.post("/api/roadmaps", body), 400, "MALFORMED_JSON");
        assertError(ann.patch("/api/roadmaps/" + id, body), 400, "MALFORMED_JSON");

        assertThat(count("roadmaps")).isEqualTo(1);
        assertThat(roadmapRow(id)).containsEntry("visibility", "PRIVATE").containsEntry("title", "Learn C++");
    }

    @Test
    void theOwnerChangesTheMetadata() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        String path = "/api/roadmaps/" + id;

        JsonNode changed = ApiClient.body(ann.patch(path, Map.of("goalText", "a goal")));
        assertThat(changed.get("title").asText()).isEqualTo("Learn C++");
        assertThat(changed.get("goalText").asText()).isEqualTo("a goal");
        assertThat(changed.get("updatedAt").asText()).isNotEqualTo(changed.get("createdAt").asText());

        changed = ApiClient.body(ann.patch(path, "{\"title\":\" New \",\"goalText\":null}"));
        assertThat(changed.get("title").asText()).isEqualTo("New");
        assertThat(changed.get("goalText").asText()).isEqualTo("a goal");

        changed = ApiClient.body(ann.patch(path, Map.of("goalText", "  ")));
        assertThat(changed.get("goalText").isNull()).isTrue();
        assertThat(roadmapRow(id)).containsEntry("goal_text", null).containsEntry("title", "New");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"title\":\"\"}", "{\"title\":\" \"}"})
    void aTitleCannotBeRemoved(String body) throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);

        assertError(ann.patch("/api/roadmaps/" + id, body), 400, "VALIDATION_FAILED");

        assertThat(roadmapRow(id)).containsEntry("title", "Learn C++");
    }

    @Test
    void aLoginAndTheCsrfTokenAreNeeded() throws Exception {
        ApiClient ann = signIn("ann");
        String path = "/api/roadmaps/" + create(ann);
        ApiClient nobody = new ApiClient(port);

        assertError(nobody.post("/api/roadmaps", Map.of("title", "a")), 401, "UNAUTHORIZED");
        assertError(nobody.get(path), 401, "UNAUTHORIZED");
        assertError(nobody.patch(path, Map.of("title", "a")), 401, "UNAUTHORIZED");
        assertError(nobody.delete(path), 401, "UNAUTHORIZED");

        assertError(ann.send("POST", "/api/roadmaps", "{\"title\":\"a\"}", Map.of()), 403, "FORBIDDEN");
        assertError(ann.send("PATCH", path, "{\"title\":\"a\"}", Map.of()), 403, "FORBIDDEN");
        assertError(ann.send("DELETE", path, null, Map.of()), 403, "FORBIDDEN");
        assertThat(count("roadmaps")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"USER", "ADMIN"})
    void someoneElsesRoadmapLooksLikeAMissingOne(String role) throws Exception {
        String id = create(signIn("ann"));
        ApiClient other = signIn("bob", role);

        sameAsMissing(other, id);

        assertThat(roadmapRow(id)).containsEntry("title", "Learn C++").containsEntry("deleted_at", null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUBLIC", "UNLISTED"})
    void noVisibilityGivesAccessYet(String visibility) throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        jdbc.sql("UPDATE roadmaps SET visibility = ?, share_token = 'token'").param(visibility).update();

        sameAsMissing(signIn("bob"), id);
        assertError(new ApiClient(port).get("/api/roadmaps/" + id), 401, "UNAUTHORIZED");
        assertThat(ApiClient.body(ann.get("/api/roadmaps/" + id)).get("visibility").asText()).isEqualTo(visibility);
    }

    @Test
    void aDeletedRoadmapIsGoneForItsOwnerAndItsVersionsStay() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        UUID version = jdbc.sql("INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) "
                + "VALUES (?, 1, 'USER') RETURNING id").param(UUID.fromString(id)).query(UUID.class).single();
        jdbc.sql("INSERT INTO nodes (version_id, node_key, title, tier, estimated_minutes, xp_value, "
                + "is_required_goal) VALUES (?, gen_random_uuid(), 't', 1, 5, 5, true)").param(version).update();
        jdbc.sql("UPDATE roadmaps SET latest_version_id = ?").param(version).update();

        HttpResponse<String> deleted = ann.delete("/api/roadmaps/" + id);

        assertThat(deleted.statusCode()).as(deleted.body()).isEqualTo(204);
        String missing = "/api/roadmaps/" + UUID.randomUUID();
        for (HttpResponse<String> gone : everyMethod(ann, id)) {
            assertError(gone, 404, "NOT_FOUND");
            assertThat(gone.body()).isEqualTo(ann.get(missing).body());
        }
        assertThat(roadmapRow(id).get("deleted_at")).isNotNull();
        assertThat(count("roadmap_versions")).isEqualTo(1);
        assertThat(count("nodes")).isEqualTo(1);
    }

    @Test
    void anIdThatIsNotAUuidIsABadRequest() throws Exception {
        assertError(signIn("ann").get("/api/roadmaps/nope"), 400, "BAD_REQUEST");
    }

    private void sameAsMissing(ApiClient client, String id) throws Exception {
        String missing = UUID.randomUUID().toString();
        var theirs = everyMethod(client, id);
        var none = everyMethod(client, missing);
        for (int i = 0; i < theirs.length; i++) {
            assertError(theirs[i], 404, "NOT_FOUND");
            assertThat(theirs[i].body()).isEqualTo(none[i].body());
        }
    }

    /** Every method on one roadmap. */
    @SuppressWarnings("unchecked")
    private static HttpResponse<String>[] everyMethod(ApiClient client, String id) throws Exception {
        String path = "/api/roadmaps/" + id;
        return new HttpResponse[] {client.get(path), client.patch(path, Map.of("title", "mine")),
                client.delete(path)};
    }
}
