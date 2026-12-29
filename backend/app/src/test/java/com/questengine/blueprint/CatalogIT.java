package com.questengine.blueprint;

import static com.questengine.ApiClient.assertError;
import static com.questengine.blueprint.TemplateSamples.list;
import static com.questengine.blueprint.TemplateSamples.nodeAt;
import static com.questengine.blueprint.TemplateSamples.template;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

/** Listing the catalog and reading its roadmaps (task 1.5.5). */
class CatalogIT extends RoadmapApiTest {

    @Autowired
    private TemplateLoader loader;

    @TempDir
    private Path temp;

    @Test
    void anEmptyCatalogListsNothing() throws Exception {
        assertThat(signIn("ann").get("/api/catalog").body()).isEqualTo("{\"entries\":[]}");
    }

    @Test
    void theCatalogListsEachGoalWithItsRoadmapAndTotals() throws Exception {
        Map<String, Object> zed = template("zed", 1);
        zed.put("goal", "Brew tea");
        zed.put("aliases", list("Tea making", "Infusions"));
        nodeAt(zed, 1).put("estimatedMinutes", 90);
        load(template("apple", 1), zed);
        ApiClient ann = signIn("ann");

        JsonNode entries = ApiClient.body(ann.get("/api/catalog")).get("entries");

        // In the order of the goals.
        assertThat(entries).extracting(e -> e.get("goal").asText()).containsExactly("Brew tea", "Learn apple");
        JsonNode tea = entries.get(0);
        assertThat(tea.fieldNames()).toIterable().containsExactlyInAnyOrder("goal", "aliases", "roadmapId", "title",
                "summary", "versionNo", "nodeCount", "estimatedMinutes");
        assertThat(tea.get("aliases")).extracting(JsonNode::asText).containsExactly("Infusions", "Tea making");
        assertThat(tea.get("roadmapId").asText()).isEqualTo(roadmapId("zed").toString());
        assertThat(tea.get("title").asText()).isEqualTo("The zed path");
        assertThat(tea.get("summary").asText()).isEqualTo("A made-up roadmap for zed.");
        assertThat(tea.get("versionNo").asInt()).isEqualTo(1);
        assertThat(tea.get("nodeCount").asInt()).isEqualTo(2);
        assertThat(tea.get("estimatedMinutes").asInt()).isEqualTo(120);
    }

    @Test
    void theTotalsAreThoseOfTheLatestVersion() throws Exception {
        load(template("made-up", 1));
        Map<String, Object> next = template("made-up", 2);
        nodeAt(next, 0).put("estimatedMinutes", 45);
        new CatalogFiles(temp).approved(next);
        loader.load(new CatalogFiles(temp).location());

        JsonNode entry = ApiClient.body(signIn("ann").get("/api/catalog")).at("/entries/0");

        assertThat(entry.get("versionNo").asInt()).isEqualTo(2);
        assertThat(entry.get("nodeCount").asInt()).isEqualTo(2);
        assertThat(entry.get("estimatedMinutes").asInt()).isEqualTo(75);
    }

    @Test
    void theCatalogAndItsRoadmapsNeedASession() throws Exception {
        load(template("made-up", 1));
        ApiClient nobody = new ApiClient(port);

        assertError(nobody.get("/api/catalog"), 401, "UNAUTHORIZED");
        assertError(nobody.get("/api/roadmaps/" + roadmapId("made-up")), 401, "UNAUTHORIZED");
    }

    @Test
    void anySignedInUserReadsAListedRoadmap() throws Exception {
        load(template("made-up", 1));

        HttpResponse<String> response = signIn("ann").get("/api/roadmaps/" + roadmapId("made-up"));

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode roadmap = ApiClient.body(response);
        assertThat(roadmap.get("title").asText()).isEqualTo("The made-up path");
        assertThat(roadmap.get("visibility").asText()).isEqualTo("PUBLIC");
        assertThat(roadmap.at("/latestVersion/nodes")).hasSize(2);
        assertThat(roadmap.at("/latestVersion/edges")).hasSize(1);
        assertThat(response.body()).doesNotContain("ownerId", "quest-engine", "approved", "sha256");
        assertThat(roadmap.get("editable").asBoolean()).isFalse();
        assertThat(roadmap.get("origin").isNull()).isTrue();
    }

    @Test
    void aCuratedRoadmapIsNobodysOwnSoNobodyListsIt() throws Exception {
        load(template("made-up", 1));

        for (ApiClient client : List.of(signIn("ann"), signIn("root", "ADMIN"))) {
            assertThat(ApiClient.body(client.get("/api/roadmaps")).get("roadmaps")).isEmpty();
        }
    }

    @Test
    void aRetiredEntryIsNeitherListedNorReadable() throws Exception {
        load(template("made-up", 1), template("other", 1));
        UUID retired = roadmapId("made-up");
        jdbc.sql("UPDATE catalog_entries SET active = false WHERE template_key = 'made-up'").update();
        ApiClient ann = signIn("ann");

        assertThat(ApiClient.body(ann.get("/api/catalog")).get("entries"))
                .extracting(e -> e.get("goal").asText()).containsExactly("Learn other");
        assertError(ann.get("/api/roadmaps/" + retired), 404, "NOT_FOUND");
    }

    @Test
    void aDeletedRoadmapIsNeitherListedNorReadableThoughItsEntryIsActive() throws Exception {
        load(template("made-up", 1), template("other", 1));
        UUID deleted = roadmapId("made-up");
        jdbc.sql("UPDATE roadmaps SET deleted_at = now() WHERE id = ?").param(deleted).update();
        ApiClient ann = signIn("ann");

        assertThat(ApiClient.body(ann.get("/api/catalog")).get("entries"))
                .extracting(e -> e.get("goal").asText()).containsExactly("Learn other");
        assertError(ann.get("/api/roadmaps/" + deleted), 404, "NOT_FOUND");
    }

    @Test
    void usersAndAdministratorsCannotChangeOrDeleteACuratedRoadmap() throws Exception {
        load(template("made-up", 1));
        UUID id = roadmapId("made-up");
        String path = "/api/roadmaps/" + id;
        Map<String, Object> row = roadmapRow(id.toString());

        for (ApiClient client : List.of(signIn("ann"), signIn("root", "ADMIN"))) {
            assertError(client.patch(path, Map.of("title", "Mine now")), 404, "NOT_FOUND");
            assertError(client.put(path + "/draft", Drafts.simple(row.get("latest_version_id").toString())), 404,
                    "NOT_FOUND");
            assertError(client.delete(path), 404, "NOT_FOUND");
        }

        assertThat(roadmapRow(id.toString())).isEqualTo(row);
        assertThat(count("roadmap_versions")).isEqualTo(1);
    }

    @Test
    void anotherPublicRoadmapIsStillOwnerOnly() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        jdbc.sql("UPDATE roadmaps SET visibility = 'PUBLIC'").update();

        assertError(signIn("bob").get("/api/roadmaps/" + id), 404, "NOT_FOUND");
        assertThat(ann.get("/api/roadmaps/" + id).statusCode()).isEqualTo(200);
    }

    @SafeVarargs
    private void load(Map<String, Object>... templates) {
        CatalogFiles files = new CatalogFiles(temp);
        for (Map<String, Object> each : templates) {
            files.approved(each);
        }
        loader.load(files.location());
    }

    private UUID roadmapId(String template) {
        return jdbc.sql("SELECT roadmap_id FROM catalog_entries WHERE template_key = ?").param(template)
                .query(UUID.class).single();
    }
}
