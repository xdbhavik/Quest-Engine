package com.questengine.blueprint;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Listing your own roadmaps, and whether a roadmap read may be changed. */
class RoadmapListIT extends RoadmapApiTest {

    @Test
    void aNewUserHasNone() throws Exception {
        JsonNode list = ApiClient.body(signIn("ann").get("/api/roadmaps"));

        assertThat(list.fieldNames()).toIterable().containsExactlyInAnyOrder("roadmaps", "page", "hasMore");
        assertThat(list.get("roadmaps")).isEmpty();
        assertThat(list.get("page").asInt()).isZero();
        assertThat(list.get("hasMore").asBoolean()).isFalse();
    }

    @Test
    void onlyYourOwnUndeletedRoadmapsAreListedNewestUpdateFirst() throws Exception {
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");
        String first = create(ann);
        String second = create(ann);
        String deleted = create(ann);
        String bobs = create(bob);
        jdbc.sql("UPDATE roadmaps SET visibility = 'PUBLIC'").update();
        assertThat(ann.delete("/api/roadmaps/" + deleted).statusCode()).isEqualTo(204);
        assertThat(ids(ann, "")).containsExactly(second, first);

        assertThat(ann.put("/api/roadmaps/" + first + "/draft", Drafts.simple(null)).statusCode()).isEqualTo(200);

        assertThat(ids(ann, "")).containsExactly(first, second);
        assertThat(ids(bob, "")).containsExactly(bobs);
        HttpResponse<String> response = ann.get("/api/roadmaps");
        assertThat(response.body()).doesNotContain("ownerId", "nodes");
        JsonNode roadmaps = ApiClient.body(response).get("roadmaps");
        assertThat(roadmaps.get(0).get("latestVersionNo").asInt()).isEqualTo(1);
        assertThat(roadmaps.get(1).get("latestVersionNo").isNull()).isTrue();
    }

    @Test
    void theListIsPaged() throws Exception {
        ApiClient ann = signIn("ann");
        String newest = create(ann);
        jdbc.sql("""
                INSERT INTO roadmaps (owner_id, title, updated_at)
                SELECT owner_id, 'Older ' || n, updated_at - n * interval '1 minute'
                FROM roadmaps, generate_series(1, ?) n""")
                .param(RoadmapService.PAGE_SIZE)
                .update();

        JsonNode first = ApiClient.body(ann.get("/api/roadmaps"));
        JsonNode second = ApiClient.body(ann.get("/api/roadmaps?page=1"));

        assertThat(first.get("roadmaps")).hasSize(RoadmapService.PAGE_SIZE);
        assertThat(first.get("hasMore").asBoolean()).isTrue();
        assertThat(first.at("/roadmaps/0/id").asText()).isEqualTo(newest);
        assertThat(second.get("roadmaps")).hasSize(1);
        assertThat(second.get("page").asInt()).isEqualTo(1);
        assertThat(second.get("hasMore").asBoolean()).isFalse();
        assertThat(second.at("/roadmaps/0/title").asText()).isEqualTo("Older " + RoadmapService.PAGE_SIZE);
        assertThat(ids(ann, "?page=2")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "100001", "2147483648", "one", "1.5"})
    void aBadPageIsRefused(String page) throws Exception {
        HttpResponse<String> response = signIn("ann").get("/api/roadmaps?page=" + page);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        assertThat(ApiClient.body(response).get("code").asText()).isIn("VALIDATION_FAILED", "BAD_REQUEST");
    }

    @Test
    void listingNeedsASession() throws Exception {
        assertError(new ApiClient(port).get("/api/roadmaps"), 401, "UNAUTHORIZED");
    }

    @Test
    void theOwnerMayEditARoadmap() throws Exception {
        ApiClient ann = signIn("ann");

        JsonNode roadmap = ApiClient.body(ann.get("/api/roadmaps/" + create(ann)));

        assertThat(roadmap.get("editable").asBoolean()).isTrue();
        assertThat(roadmap.get("origin").isNull()).as("made here").isTrue();
    }

    private static List<String> ids(ApiClient client, String query) throws Exception {
        List<String> ids = new ArrayList<>();
        ApiClient.body(client.get("/api/roadmaps" + query)).get("roadmaps")
                .forEach(roadmap -> ids.add(UUID.fromString(roadmap.get("id").asText()).toString()));
        return ids;
    }
}
