package com.questengine.blueprint;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A draft of the largest size allowed, packed with tiny list elements, is answered quickly and briefly. */
class DraftBoundsIT extends RoadmapApiTest {

    private static final int DRAFT_LIMIT = 4 * 1024 * 1024;
    private static final String NODE = "{\"key\":\"new:%s\",\"title\":\"t\",\"tier\":1,\"estimatedMinutes\":5,"
            + "\"requiredGoal\":true,\"checklist\":[%s],\"resources\":[%s]}";

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"nodes\":[#],\"edges\":[]}",
            "{\"nodes\":[],\"edges\":[#]}",
            "{\"nodes\":[{\"checklist\":[#]}],\"edges\":[]}",
            "{\"nodes\":[{\"resources\":[#]}],\"edges\":[]}",
    })
    void aListFullOfEmptyObjectsIsRefusedQuickly(String shape) throws Exception {
        JsonNode error = refused(filled(shape, "{}"), 400, "VALIDATION_FAILED");

        assertThat(error.at("/details/fields").size()).isBetween(1, 100);
    }

    @Test
    void anOverlongNodeListStillGetsTheLimitFailure() throws Exception {
        String nodes = IntStream.range(0, 201).mapToObj(i -> NODE.formatted(i, "", ""))
                .collect(Collectors.joining(","));
        // What follows the first element over the limit is never built, so its shape does not matter.
        String body = filled("{\"nodes\":[" + nodes + ",#],\"edges\":[]}",
                "5,\"x\",null,true,[[{}]],{\"unknown\":{\"a\":[1]}},{\"tier\":\"one\"}");

        JsonNode error = refused(body, 422, "INVALID_GRAPH");

        assertThat(error.at("/details/failures").findValuesAsText("code")).containsExactly("TOO_MANY_NODES");
    }

    @Test
    void anOverlongEdgeListStillGetsTheLimitFailure() throws Exception {
        String edges = String.join(",", Collections.nCopies(1001, "{\"from\":\"new:0\",\"to\":\"new:0\"}"));
        String body = filled("{\"nodes\":[" + NODE.formatted(0, "", "") + "],\"edges\":[" + edges + ",#]}",
                "7,{\"unknown\":1},[]");

        JsonNode error = refused(body, 422, "INVALID_GRAPH");

        assertThat(error.at("/details/failures").findValuesAsText("code")).containsExactly("TOO_MANY_EDGES");
    }

    @ParameterizedTest
    @ValueSource(strings = {"checklist", "resources"})
    void anOverlongListInANodeIsStillInvalid(String list) throws Exception {
        String valid = list.equals("checklist")
                ? "{\"label\":\"l\",\"estimatedMinutes\":5}"
                : "{\"kind\":\"DOC\",\"url\":\"https://example.com\",\"title\":\"t\",\"cost\":\"FREE\","
                        + "\"language\":\"en\"}";
        int cap = list.equals("checklist") ? 20 : 10;
        String items = String.join(",", Collections.nCopies(cap + 1, valid));
        String node = list.equals("checklist")
                ? NODE.formatted(0, items + ",#", "")
                : NODE.formatted(0, "", items + ",#");

        JsonNode error = refused(filled("{\"nodes\":[" + node + "],\"edges\":[]}", "3,{\"unknown\":1}"), 400,
                "VALIDATION_FAILED");

        assertThat(error.at("/details/fields").findValuesAsText("field")).containsExactly("nodes[0]." + list);
    }

    /** The most elements the bounds let through: every list full of objects with nothing in them. */
    @Test
    void theWorstCaseWithinTheBoundsIsSmallToo() throws Exception {
        String items = String.join(",", Collections.nCopies(100, "{}"));
        String node = "{\"checklist\":[" + items + "],\"resources\":[" + items + "]}";
        String nodes = String.join(",", Collections.nCopies(300, node));
        String edges = String.join(",", Collections.nCopies(2000, "{}"));

        JsonNode error = refused("{\"nodes\":[" + nodes + "],\"edges\":[" + edges + "]}", 400, "VALIDATION_FAILED");

        assertThat(error.at("/details/fields").size()).isEqualTo(100);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"nodes\":{},\"edges\":[]}", "{\"nodes\":[],\"edges\":5}",
            "{\"nodes\":[5],\"edges\":[]}", "{\"nodes\":[{\"checklist\":\"a\"}],\"edges\":[]}",
            "{\"nodes\":[{},{},"})
    void aListOfTheWrongShapeIsMalformed(String body) throws Exception {
        refused(body, 400, "MALFORMED_JSON");
    }

    /** Sorting this many combining marks for NFC would take many minutes. */
    @ParameterizedTest
    @ValueSource(strings = {"title", "description"})
    void aHugeRunOfCombiningMarksIsRefusedQuickly(String field) throws Exception {
        String shape = "{\"nodes\":[" + NODE.formatted(0, "", "") + "],\"edges\":[]}";
        String open = field.equals("title") ? "\"title\":\"" : "\"description\":\"";
        shape = field.equals("title")
                ? shape.replace(open + "t\"", open + "a#\"")
                : shape.replace("\"tier\"", open + "a#\",\"tier\"");
        // Each mark is two bytes, so the body comes just under the limit.
        int marks = (DRAFT_LIMIT - shape.length()) / 4;
        String body = shape.replace("#", "\u0301".repeat(marks) + "\u0316".repeat(marks));
        assertThat(body.getBytes(StandardCharsets.UTF_8).length).isBetween(DRAFT_LIMIT - 8, DRAFT_LIMIT);

        JsonNode error = refused(body, 400, "VALIDATION_FAILED");

        assertThat(error.at("/details/fields").findValuesAsText("field")).containsExactly("nodes[0]." + field);
    }

    /** Repeats the elements where {@code #} stands until the body is as large as a draft may be. */
    private static String filled(String shape, String elements) {
        int room = DRAFT_LIMIT - shape.length() + 1;
        String repeated = (elements + ",").repeat((room + 1) / (elements.length() + 1));
        String body = shape.replace("#", repeated.substring(0, repeated.length() - 1));
        assertThat(body.length()).isBetween(DRAFT_LIMIT - elements.length() - 1, DRAFT_LIMIT);
        return body;
    }

    private JsonNode refused(String body, int status, String code) throws Exception {
        ApiClient ann = signIn("ann");
        String path = "/api/roadmaps/" + create(ann) + "/draft";

        long start = System.nanoTime();
        HttpResponse<String> response = ann.put(path, body);
        Duration took = Duration.ofNanos(System.nanoTime() - start);

        JsonNode error = assertError(response, status, code);
        assertThat(response.body().length()).isLessThan(20_000);
        assertThat(took).isLessThan(Duration.ofSeconds(10));
        assertThat(count("roadmap_versions")).isZero();
        return error;
    }
}
