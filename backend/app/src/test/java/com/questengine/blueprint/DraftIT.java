package com.questengine.blueprint;

import static com.questengine.ApiClient.assertError;
import static com.questengine.blueprint.Drafts.draft;
import static com.questengine.blueprint.Drafts.edge;
import static com.questengine.blueprint.Drafts.item;
import static com.questengine.blueprint.Drafts.node;
import static com.questengine.blueprint.Drafts.resource;
import static com.questengine.blueprint.Drafts.simple;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/** PUT /api/roadmaps/{id}/draft over HTTP against real PostgreSQL. */
class DraftIT extends RoadmapApiTest {

    private static final List<String> TABLES = List.of(
            "roadmap_versions", "nodes", "edges", "node_checklist_items", "node_resources");

    @Autowired
    private DataSource dataSource;

    @Test
    void theFirstSaveMakesVersionOne() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        Map<String, Object> basics = node("new:basics", false);
        basics.put("description", "Types\nand loops");
        basics.put("estimatedMinutes", 497);
        basics.put("position", Map.of("x", 10.5, "y", -3));
        basics.put("prerequisiteMode", "ALL");
        basics.put("checklist", List.of(item(null, "first"), item(null, "second")));
        Map<String, Object> link = resource("https://example.com/guide");
        link.put("level", "BEGINNER");
        basics.put("resources", List.of(link, resource("http://example.com/video")));

        JsonNode saved = saved(ann, id,
                draft(null, List.of(basics, node("new:game", true)), List.of(edge("new:basics", "new:game"))));

        JsonNode version = saved.get("version");
        assertThat(version.fieldNames()).toIterable()
                .containsExactly("id", "versionNo", "parentVersionId", "createdBy", "createdAt", "nodes", "edges");
        assertThat(version.get("versionNo").asInt()).isEqualTo(1);
        assertThat(version.get("parentVersionId").isNull()).isTrue();
        assertThat(version.get("createdBy").asText()).isEqualTo("USER");

        assertThat(saved.get("assignedKeys").fieldNames()).toIterable()
                .containsExactlyInAnyOrder("new:basics", "new:game");
        String basicsKey = saved.at("/assignedKeys/new:basics").asText();
        String gameKey = saved.at("/assignedKeys/new:game").asText();
        assertThat(UUID.fromString(basicsKey)).isNotEqualTo(UUID.fromString(gameKey));
        assertThat(version.at("/edges/0/from").asText()).isEqualTo(basicsKey);
        assertThat(version.at("/edges/0/to").asText()).isEqualTo(gameKey);

        JsonNode node = byTitle(version, "Node new:basics");
        assertThat(node.get("key").asText()).isEqualTo(basicsKey);
        assertThat(node.get("description").asText()).isEqualTo("Types\nand loops");
        assertThat(node.get("xpValue").asInt()).isEqualTo(99);
        assertThat(node.at("/position/x").asDouble()).isEqualTo(10.5);
        assertThat(node.get("checklist").findValuesAsText("label")).containsExactly("first", "second");
        assertThat(node.at("/checklist/0/key").asText()).isNotEqualTo(node.at("/checklist/1/key").asText());
        assertThat(node.get("resources").findValuesAsText("url"))
                .containsExactly("https://example.com/guide", "http://example.com/video");
        assertThat(node.at("/resources/0/level").asText()).isEqualTo("BEGINNER");
        assertThat(node.at("/resources/1/level").isNull()).isTrue();

        JsonNode read = ApiClient.body(ann.get("/api/roadmaps/" + id));
        assertThat(read.get("latestVersion")).isEqualTo(version);
        assertThat(read.get("latestVersionId")).isEqualTo(version.get("id"));
        assertThat(read.get("latestVersionNo").asInt()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM nodes WHERE created_at IS NOT NULL AND updated_at IS NOT NULL")
                .query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void aLaterSaveKeepsKeysAndLeavesOldVersionsAsTheyWere() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        Map<String, Object> a = node("new:a", false);
        a.put("checklist", List.of(item(null, "kept")));
        JsonNode first = saved(ann, id,
                draft(null, List.of(a, node("new:b", true)), List.of(edge("new:a", "new:b"))));
        String aKey = first.at("/assignedKeys/new:a").asText();
        String bKey = first.at("/assignedKeys/new:b").asText();
        String itemKey = byTitle(first.get("version"), "Node new:a").at("/checklist/0/key").asText();
        String firstId = first.at("/version/id").asText();
        List<String> before = rows();

        Map<String, Object> changed = node(aKey, false);
        changed.put("title", "Renamed");
        changed.put("checklist", List.of(item(null, "added"), item(itemKey, "kept and renamed")));
        JsonNode second = saved(ann, id, draft(firstId,
                List.of(changed, node(bKey, false), node("new:c", true)),
                List.of(edge(aKey, bKey), edge(bKey, "new:c"))));

        assertThat(second.at("/version/versionNo").asInt()).isEqualTo(2);
        assertThat(second.at("/version/parentVersionId").asText()).isEqualTo(firstId);
        assertThat(second.get("assignedKeys").fieldNames()).toIterable().containsExactly("new:c");
        JsonNode renamed = byTitle(second.get("version"), "Renamed");
        assertThat(renamed.get("key").asText()).isEqualTo(aKey);
        assertThat(renamed.at("/checklist/1/key").asText()).isEqualTo(itemKey);
        assertThat(renamed.at("/checklist/0/key").asText()).isNotEqualTo(itemKey);
        assertThat(byTitle(second.get("version"), "Node " + bKey).get("key").asText()).isEqualTo(bKey);
        assertThat(rows()).containsAll(before).hasSizeGreaterThan(before.size());

        // Dropping a node is a change like any other.
        JsonNode third = saved(ann, id,
                draft(second.at("/version/id").asText(), List.of(node(bKey, true)), List.of()));
        assertThat(third.at("/version/versionNo").asInt()).isEqualTo(3);
        assertThat(third.at("/version/nodes").size()).isEqualTo(1);
        assertThat(rows()).containsAll(before);
    }

    static Stream<Arguments> invalidGraphs() {
        List<Map<String, Object>> ab = List.of(node("new:a", false), node("new:b", true));
        Map<String, Object> either = node("new:a", true);
        either.put("prerequisiteMode", "ANY");
        return Stream.of(
                Arguments.of("CYCLE", draft(null, List.of(node("new:a", false), node("new:b", false),
                        node("new:g", true)), List.of(edge("new:a", "new:b"), edge("new:b", "new:a"),
                        edge("new:b", "new:g"))), List.of("new:a", "new:b")),
                Arguments.of("NO_TERMINAL_GOAL", draft(null, List.of(node("new:a", false)), List.of()),
                        List.of("new:a")),
                Arguments.of("NO_PATH_TO_GOAL", draft(null, ab, List.of()), List.of("new:a")),
                Arguments.of("MISSING_ENDPOINT", draft(null, List.of(node("new:a", true)),
                        List.of(edge("new:zzz", "new:a"))), List.of("new:zzz", "new:a")),
                Arguments.of("DUPLICATE_EDGE", draft(null, ab,
                        List.of(edge("new:a", "new:b"), edge("new:a", "new:b"))), List.of("new:a", "new:b")),
                Arguments.of("SELF_EDGE", draft(null, List.of(node("new:a", true)),
                        List.of(edge("new:a", "new:a"))), List.of("new:a")),
                Arguments.of("DUPLICATE_NODE_KEY", draft(null, List.of(node("new:a", true), node("new:a", true)),
                        List.of()), List.of("new:a")),
                Arguments.of("UNSUPPORTED_PREREQUISITE_MODE", draft(null, List.of(either), List.of()),
                        List.of("new:a")),
                Arguments.of("TOO_MANY_NODES", draft(null, goals(201), List.of()), List.of()),
                Arguments.of("TOO_MANY_EDGES", draft(null, ab,
                        IntStream.range(0, 1001).mapToObj(i -> edge("new:a", "new:b")).toList()), List.of()));
    }

    @ParameterizedTest
    @MethodSource("invalidGraphs")
    void anInvalidGraphIsRefusedAndWritesNothing(String code, Map<String, Object> draft, List<String> keys)
            throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);

        JsonNode error = assertError(save(ann, id, draft), 422, "INVALID_GRAPH");

        JsonNode failure = failure(error, code);
        List<String> named = new ArrayList<>();
        failure.get("nodeKeys").forEach(key -> named.add(key.asText()));
        assertThat(named).containsExactlyInAnyOrderElementsOf(keys);
        assertThat(failure.get("message").asText()).isNotBlank();
        nothingWritten(id);
    }

    @Test
    void everyFailureIsReportedAtOnce() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        Map<String, Object> either = node("new:d", false);
        either.put("prerequisiteMode", "ANY");

        JsonNode error = assertError(save(ann, id, draft(null,
                List.of(node("new:a", false), node("new:b", false), either, node("new:g", true)),
                List.of(edge("new:a", "new:b"), edge("new:b", "new:a"), edge("new:g", "new:g"),
                        edge("new:x", "new:g")))), 422, "INVALID_GRAPH");

        assertThat(error.at("/details/failures").findValuesAsText("code")).contains(
                "CYCLE", "NO_PATH_TO_GOAL", "MISSING_ENDPOINT", "SELF_EDGE", "UNSUPPORTED_PREREQUISITE_MODE");
        nothingWritten(id);
    }

    @Test
    void anOverLimitGraphGetsOnlyTheLimitFailuresAndASmallAnswer() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        List<Map<String, Object>> broken =
                IntStream.range(0, 1001).mapToObj(i -> edge("new:missing" + i, "new:gone")).toList();

        // Even a key that would be refused is not looked at.
        List<Map<String, Object>> nodes = new ArrayList<>(goals(200));
        nodes.add(node(UUID.randomUUID().toString(), false));
        HttpResponse<String> response = save(ann, id, draft(null, nodes, broken));

        JsonNode error = assertError(response, 422, "INVALID_GRAPH");
        assertThat(error.at("/details/failures").findValuesAsText("code"))
                .containsExactly("TOO_MANY_NODES", "TOO_MANY_EDGES");
        assertThat(response.body().length()).isLessThan(600);
        nothingWritten(id);
    }

    @Test
    void aSaveFromAnythingButTheLatestVersionIsRefused() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        String other = create(ann);
        String otherVersion = saved(ann, other, simple(null)).at("/version/id").asText();

        // Before the first save there is no version to have started from.
        JsonNode early = assertError(save(ann, id, simple(UUID.randomUUID().toString())), 409, "CONFLICT");
        assertThat(early.get("details").isEmpty()).isTrue();

        String firstId = saved(ann, id, simple(null)).at("/version/id").asText();
        String secondId = saved(ann, id, simple(firstId)).at("/version/id").asText();
        int versions = count("roadmap_versions");

        for (String base : new String[] {null, firstId, otherVersion, UUID.randomUUID().toString()}) {
            JsonNode error = assertError(save(ann, id, simple(base)), 409, "CONFLICT");
            assertThat(error.at("/details/latestVersionId").asText()).isEqualTo(secondId);
            assertThat(error.at("/details/latestVersionNo").asInt()).isEqualTo(2);
        }
        assertThat(count("roadmap_versions")).isEqualTo(versions);
    }

    @Test
    void twoSavesFromTheSameBaseMakeOneVersion() throws Exception {
        ApiClient ann = signIn("ann");
        ApiClient again = signInAgain("ann");
        String id = create(ann);
        String base = saved(ann, id, simple(null)).at("/version/id").asText();

        List<HttpResponse<String>> answers = whileTheRoadmapIsLocked(
                () -> save(ann, id, simple(base)), () -> save(again, id, simple(base)));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 409);
        JsonNode winner = ApiClient.body(answers.get(answers.get(0).statusCode() == 200 ? 0 : 1));
        JsonNode loser = ApiClient.body(answers.get(answers.get(0).statusCode() == 200 ? 1 : 0));
        // The loser is told what it lost to, which it can only know by waiting for the winner to finish.
        assertThat(loser.at("/details/latestVersionId").asText()).isEqualTo(winner.at("/version/id").asText());
        assertThat(loser.at("/details/latestVersionNo").asInt()).isEqualTo(2);
        assertThat(count("roadmap_versions")).isEqualTo(2);
        assertThat(count("nodes")).isEqualTo(4);
    }

    @Test
    void aMetadataChangeDuringASaveLosesNothing() throws Exception {
        ApiClient ann = signIn("ann");
        ApiClient again = signInAgain("ann");
        String id = create(ann);

        List<HttpResponse<String>> answers = whileTheRoadmapIsLocked(
                () -> save(ann, id, simple(null)),
                () -> again.patch("/api/roadmaps/" + id, Map.of("title", "Renamed")));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(200, 200);
        assertThat(roadmapRow(id)).containsEntry("title", "Renamed");
        assertThat(roadmapRow(id).get("latest_version_id")).isNotNull();
    }

    @Test
    void aFailureAtTheLastStepLeavesNothingBehind() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        jdbc.sql("CREATE FUNCTION refuse_advance() RETURNS trigger LANGUAGE plpgsql AS "
                + "$$ BEGIN RAISE EXCEPTION 'refused by the test'; END $$").update();
        try {
            jdbc.sql("CREATE TRIGGER refuse_advance BEFORE UPDATE OF latest_version_id ON roadmaps "
                    + "FOR EACH ROW EXECUTE FUNCTION refuse_advance()").update();
            Map<String, Object> a = node("new:a", true);
            a.put("checklist", List.of(item(null, "l")));
            a.put("resources", List.of(resource("https://example.com")));

            assertError(save(ann, id, draft(null, List.of(a), List.of())), 500, "INTERNAL_ERROR");

            nothingWritten(id);
        } finally {
            jdbc.sql("DROP FUNCTION refuse_advance() CASCADE").update();
        }
    }

    @Test
    void theClientsXpIsIgnored() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        Map<String, Object> a = node("new:a", true);
        a.put("xpValue", 100000);

        JsonNode saved = saved(ann, id, draft(null, List.of(a), List.of()));

        assertThat(saved.at("/version/nodes/0/xpValue").asInt()).isEqualTo(6);
        assertThat(jdbc.sql("SELECT xp_value FROM nodes").query(Integer.class).single()).isEqualTo(6);
    }

    @Test
    void textIsStoredCleanedAndMarkupStaysText() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        Map<String, Object> a = node("new:a", true);
        a.put("title", "<script>alert(1)</script>\u0000");
        a.put("description", "<b onclick=x()>vector<int></b>\u202E");
        a.put("checklist", List.of(item(null, "<img src=x>\u0007")));
        Map<String, Object> link = resource("https://example.com/?q=%3Cscript%3E");
        link.put("title", "\u2066<i>guide</i>\u2069");
        link.put("language", " en\u0000 ");
        a.put("resources", List.of(link));

        JsonNode node = saved(ann, id, draft(null, List.of(a), List.of())).at("/version/nodes/0");

        assertThat(node.get("title").asText()).isEqualTo("<script>alert(1)</script>");
        assertThat(node.get("description").asText()).isEqualTo("<b onclick=x()>vector<int></b>");
        assertThat(node.at("/checklist/0/label").asText()).isEqualTo("<img src=x>");
        assertThat(node.at("/resources/0/title").asText()).isEqualTo("<i>guide</i>");
        assertThat(node.at("/resources/0/language").asText()).isEqualTo("en");
    }

    static Stream<Arguments> invalidFields() {
        return Stream.of(
                invalid("nodes[0].title", n -> n.put("title", " \u0000 ")),
                invalid("nodes[0].title", n -> n.put("title", "a".repeat(121))),
                invalid("nodes[0].title", n -> n.remove("title")),
                invalid("nodes[0].description", n -> n.put("description", "a".repeat(2001))),
                invalid("nodes[0].tier", n -> n.put("tier", 0)),
                invalid("nodes[0].tier", n -> n.put("tier", 21)),
                invalid("nodes[0].estimatedMinutes", n -> n.put("estimatedMinutes", 0)),
                invalid("nodes[0].estimatedMinutes", n -> n.put("estimatedMinutes", 10001)),
                invalid("nodes[0].requiredGoal", n -> n.remove("requiredGoal")),
                invalid("nodes[0].checklist", n -> n.remove("checklist")),
                invalid("nodes[0].resources", n -> n.remove("resources")),
                invalid("nodes[0].position.x", n -> n.put("position", Map.of("x", 1e9, "y", 0))),
                invalid("nodes[0].position.y", n -> n.put("position", Map.of("x", 0))),
                invalid("nodes[0].checklist", n -> n.put("checklist",
                        IntStream.range(0, 21).mapToObj(i -> item(null, "l")).toList())),
                invalid("nodes[0].checklist[0].label",
                        n -> n.put("checklist", List.of(item(null, "a".repeat(161))))),
                invalid("nodes[0].resources", n -> n.put("resources",
                        IntStream.range(0, 11).mapToObj(i -> resource("https://example.com")).toList())),
                invalid("nodes[0].resources[0].url",
                        n -> n.put("resources", List.of(resource("javascript:alert(1)")))),
                invalid("nodes[0].resources[0].url",
                        n -> n.put("resources", List.of(resource("JaVaScRiPt:alert(1)")))),
                invalid("nodes[0].resources[0].url",
                        n -> n.put("resources", List.of(resource("data:text/html,<script></script>")))),
                invalid("nodes[0].resources[0].url",
                        n -> n.put("resources", List.of(resource("  https://example.com")))));
    }

    private static Arguments invalid(String field, Consumer<Map<String, Object>> change) {
        Map<String, Object> node = node("new:a", true);
        change.accept(node);
        return Arguments.of(field, node);
    }

    @ParameterizedTest
    @MethodSource("invalidFields")
    void anInvalidFieldIsRefusedAndWritesNothing(String field, Map<String, Object> node) throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);

        JsonNode error = assertError(save(ann, id, draft(null, List.of(node), List.of())), 400, "VALIDATION_FAILED");

        assertThat(error.at("/details/fields").findValuesAsText("field")).contains(field);
        nothingWritten(id);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"nodes\":null,\"edges\":[]}",
            "{\"nodes\":[],\"edges\":null}",
            "{\"nodes\":[null],\"edges\":[]}",
            "{\"nodes\":[],\"edges\":[{\"from\":\"new:a\"}]}",
    })
    void theListsMustBeThere(String body) throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);

        assertError(ann.put("/api/roadmaps/" + id + "/draft", body), 400, "VALIDATION_FAILED");

        nothingWritten(id);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"xp\":1", "\"tier\":\"1\"", "\"tier\":1.5", "\"requiredGoal\":\"true\"", "\"title\":5",
            "\"resources\":[{\"kind\":0}]", "\"resources\":[{\"kind\":\"BOOK\"}]",
            "\"resources\":[{\"cost\":1}]",
    })
    void unknownFieldsAndWrongTypesAreRefused(String field) throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        String body = "{\"baseVersionId\":null,\"nodes\":[{" + field + "}],\"edges\":[]}";

        assertError(ann.put("/api/roadmaps/" + id + "/draft", body), 400, "MALFORMED_JSON");

        nothingWritten(id);
    }

    @Test
    void theTotalsAcrossNodesAreLimited() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        List<Map<String, Object>> items = goals(51);
        items.forEach(node -> node.put("checklist",
                IntStream.range(0, 20).mapToObj(i -> item(null, "l")).toList()));
        items.getLast().put("checklist", List.of(item(null, "l")));
        List<Map<String, Object>> links = goals(61);
        links.forEach(node -> node.put("resources",
                IntStream.range(0, 10).mapToObj(i -> resource("https://example.com")).toList()));
        links.getLast().put("resources", List.of(resource("https://example.com")));

        for (List<Map<String, Object>> nodes : List.of(items, links)) {
            assertError(save(ann, id, draft(null, nodes, List.of())), 400, "VALIDATION_FAILED");
        }
        nothingWritten(id);
    }

    @Test
    void onlyTheFirstHundredFieldErrorsAreListed() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        List<Map<String, Object>> nodes = goals(150);
        nodes.forEach(node -> node.put("tier", 0));

        JsonNode error = assertError(save(ann, id, draft(null, nodes, List.of())), 400, "VALIDATION_FAILED");

        assertThat(error.at("/details/fields").size()).isEqualTo(100);
    }

    @Test
    void onlyKeysOfTheBaseVersionAreAccepted() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        Map<String, Object> a = node("new:a", true);
        a.put("checklist", List.of(item(null, "l")));
        JsonNode mine = saved(ann, id, draft(null, List.of(a, node("new:b", true)), List.of()));
        String base = mine.at("/version/id").asText();
        String aKey = mine.at("/assignedKeys/new:a").asText();
        String bKey = mine.at("/assignedKeys/new:b").asText();
        String itemKey = byTitle(mine.get("version"), "Node new:a").at("/checklist/0/key").asText();
        String theirKey = saved(ann, create(ann), simple(null)).at("/assignedKeys/new:a").asText();
        int versions = count("roadmap_versions");

        HttpResponse<String> invented = save(ann, id,
                draft(base, List.of(node(UUID.randomUUID().toString(), true)), List.of()));
        HttpResponse<String> foreign = save(ann, id, draft(base, List.of(node(theirKey, true)), List.of()));
        assertError(invented, 400, "VALIDATION_FAILED");
        assertThat(foreign.statusCode()).isEqualTo(400);
        assertThat(foreign.body()).isEqualTo(invented.body());

        // A checklist key moved to another node.
        Map<String, Object> b = node(bKey, true);
        b.put("checklist", List.of(item(itemKey, "l")));
        assertError(save(ann, id, draft(base, List.of(node(aKey, true), b), List.of())), 400, "VALIDATION_FAILED");
        // A key from an earlier version that the base no longer has.
        String later = saved(ann, id, draft(base, List.of(node(bKey, true)), List.of())).at("/version/id").asText();
        assertError(save(ann, id, draft(later, List.of(node(aKey, true)), List.of())), 400, "VALIDATION_FAILED");

        assertThat(count("roadmap_versions")).isEqualTo(versions + 1);
    }

    @Test
    void theLargestGraphIsAccepted() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        String url = "https://example.com/" + "a".repeat(980);
        List<Map<String, Object>> nodes = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            Map<String, Object> node = node("new:" + i, i == 199);
            node.put("title", "é".repeat(120));
            // Three bytes each in UTF-8, the most a character in the limit can take.
            node.put("description", "अ".repeat(2000));
            node.put("checklist", IntStream.range(0, 5).mapToObj(j -> item(null, "अ".repeat(160))).toList());
            node.put("resources", IntStream.range(0, 3).mapToObj(j -> resource(url)).toList());
            nodes.add(node);
        }
        Set<Map<String, Object>> edges = new HashSet<>();
        for (int step = 1; edges.size() < 1000; step++) {
            for (int from = 0; from + step < 200 && edges.size() < 1000; from++) {
                edges.add(edge("new:" + from, "new:" + (from + step)));
            }
        }
        Map<String, Object> draft = draft(null, nodes, List.copyOf(edges));
        assertThat(new ObjectMapper().writeValueAsBytes(draft).length).isBetween(2_000_000, 4 * 1024 * 1024);

        JsonNode saved = saved(ann, id, draft);

        assertThat(saved.at("/version/nodes").size()).isEqualTo(200);
        assertThat(saved.at("/version/edges").size()).isEqualTo(1000);
        assertThat(saved.get("assignedKeys").size()).isEqualTo(200);
        assertThat(count("node_checklist_items")).isEqualTo(1000);
        assertThat(count("node_resources")).isEqualTo(600);
    }

    @ParameterizedTest
    @ValueSource(strings = {"USER", "ADMIN"})
    void someoneElsesRoadmapLooksLikeAMissingOne(String role) throws Exception {
        String id = create(signIn("ann"));
        ApiClient other = signIn("bob", role);

        HttpResponse<String> theirs = save(other, id, simple(null));
        assertError(theirs, 404, "NOT_FOUND");
        assertThat(theirs.body()).isEqualTo(save(other, UUID.randomUUID().toString(), simple(null)).body());
        // Not even the version conflict, or a bad graph, tells them apart.
        assertThat(save(other, id, simple(UUID.randomUUID().toString())).body()).isEqualTo(theirs.body());
        assertThat(save(other, id, draft(null, List.of(), List.of())).body()).isEqualTo(theirs.body());
        nothingWritten(id);
    }

    @Test
    void aDeletedRoadmapCannotBeSaved() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        String base = saved(ann, id, simple(null)).at("/version/id").asText();
        assertThat(ann.delete("/api/roadmaps/" + id).statusCode()).isEqualTo(204);

        assertError(save(ann, id, simple(base)), 404, "NOT_FOUND");

        assertThat(count("roadmap_versions")).isEqualTo(1);
    }

    @Test
    void savingNeedsALoginAndTheCsrfToken() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        String path = "/api/roadmaps/" + id + "/draft";

        assertError(new ApiClient(port).put(path, simple(null)), 401, "UNAUTHORIZED");
        assertError(ann.send("PUT", path, simple(null), Map.of()), 403, "FORBIDDEN");
        nothingWritten(id);
    }

    private static HttpResponse<String> save(ApiClient client, String id, Object draft) throws Exception {
        return client.put("/api/roadmaps/" + id + "/draft", draft);
    }

    private static JsonNode saved(ApiClient client, String id, Object draft) throws Exception {
        HttpResponse<String> response = save(client, id, draft);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return ApiClient.body(response);
    }

    private ApiClient signInAgain(String username) throws Exception {
        ApiClient client = new ApiClient(port);
        assertThat(client.post("/api/auth/login",
                Map.of("email", username + "@example.com", "password", "correct horse battery")).statusCode())
                .isEqualTo(200);
        return client;
    }

    private static List<Map<String, Object>> goals(int count) {
        return new ArrayList<>(IntStream.range(0, count).mapToObj(i -> node("new:" + i, true)).toList());
    }

    private static JsonNode byTitle(JsonNode version, String title) {
        for (JsonNode node : version.get("nodes")) {
            if (node.get("title").asText().equals(title)) {
                return node;
            }
        }
        throw new AssertionError("No node titled " + title);
    }

    private static JsonNode failure(JsonNode error, String code) {
        for (JsonNode failure : error.at("/details/failures")) {
            if (failure.get("code").asText().equals(code)) {
                return failure;
            }
        }
        throw new AssertionError("No " + code + " in " + error);
    }

    private void nothingWritten(String id) {
        for (String table : TABLES) {
            assertThat(count(table)).as(table).isZero();
        }
        assertThat(roadmapRow(id)).containsEntry("latest_version_id", null);
    }

    /** Every stored row of every version table, as text. */
    private List<String> rows() {
        return TABLES.stream()
                .flatMap(table -> jdbc.sql("SELECT t::text FROM " + table + " t").query(String.class).list().stream())
                .toList();
    }

    /**
     * Holds the roadmap's lock until every request is waiting for it, so that they really run at the same time. The
     * requests are started one after the other and answered in that order.
     */
    @SafeVarargs
    private List<HttpResponse<String>> whileTheRoadmapIsLocked(Callable<HttpResponse<String>>... requests)
            throws Exception {
        List<CompletableFuture<HttpResponse<String>>> answers = new ArrayList<>();
        try (Connection holder = dataSource.getConnection(); Statement sql = holder.createStatement()) {
            holder.setAutoCommit(false);
            sql.executeQuery("SELECT id FROM roadmaps FOR UPDATE").close();
            for (Callable<HttpResponse<String>> request : requests) {
                answers.add(CompletableFuture.supplyAsync(() -> {
                    try {
                        return request.call();
                    } catch (Exception ex) {
                        throw new IllegalStateException(ex);
                    }
                }));
                waitForBlocked(answers.size());
            }
            holder.commit();
        }
        List<HttpResponse<String>> responses = new ArrayList<>();
        for (CompletableFuture<HttpResponse<String>> answer : answers) {
            responses.add(answer.get(30, TimeUnit.SECONDS));
        }
        return responses;
    }

    private void waitForBlocked(int count) throws InterruptedException {
        for (int i = 0; i < 400; i++) {
            if (jdbc.sql("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'")
                    .query(Integer.class).single() >= count) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Fewer than " + count + " requests waited for the roadmap lock");
    }
}
