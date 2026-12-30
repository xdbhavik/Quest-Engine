package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** No roadmap endpoint shows or takes a preview, not even its owner's, but for the one that reports it (task 2.6.2). */
class HiddenPreviewIT extends SharedPlansTest {

    /** Its owner may use it on a preview, which {@link GenerateIT} covers. For anyone else it is missing here too. */
    private static final String REPORT = "POST /api/roadmaps/{id}/cache-report";

    @Autowired
    private ReadyPlans ready;
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping endpoints;

    @Test
    void everyEndpointOfOneRoadmapAnswersAsIfItWereMissing() throws Exception {
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");
        ReadyPlan.Copy hidden = preview("ann");
        Map<String, Object> bodies = bodies(hidden.versionId());
        String before = rows();

        // Taken from the application, so that an endpoint added later fails here until it is looked at.
        assertThat(endpoints()).containsExactlyInAnyOrderElementsOf(bodies.keySet());
        for (Map.Entry<String, Object> endpoint : bodies.entrySet()) {
            for (ApiClient client : endpoint.getKey().equals(REPORT) ? List.of(bob) : List.of(ann, bob)) {
                assertError(call(client, endpoint, hidden.roadmapId()), 404, "NOT_FOUND");
            }
        }

        assertThat(rows()).as("nothing was changed").isEqualTo(before);
        assertThat(count("enrollments")).isZero();
        assertThat(events("REPORTED")).isZero();
    }

    /** The same calls work once it is not hidden, so the answers above were about that and nothing else. */
    @Test
    void theSameCallsFindARoadmapThatIsNotHidden() throws Exception {
        ApiClient ann = signIn("ann");
        ReadyPlan.Copy copy = preview("ann");
        shown(copy.roadmapId());

        for (Map.Entry<String, Object> endpoint : bodies(copy.versionId()).entrySet()) {
            assertThat(call(ann, endpoint, copy.roadmapId()).statusCode()).as(endpoint.getKey()).isBetween(200, 204);
        }
    }

    @Test
    void theListLeavesItOut() throws Exception {
        ApiClient ann = signIn("ann");
        String own = ApiClient.body(ann.post("/api/roadmaps", Map.of("title", "Mine"))).get("id").asText();
        preview("ann");

        JsonNode list = ApiClient.body(ann.get("/api/roadmaps"));

        assertThat(list.get("roadmaps")).singleElement()
                .satisfies(item -> assertThat(item.get("id").asText()).isEqualTo(own));
        assertThat(count("roadmaps")).isEqualTo(2);
    }

    private ReadyPlan.Copy preview(String username) {
        if (count("plan_cache") == 0) {
            entry();
        }
        return (ReadyPlan.Copy) ready.find(idOf(username), RUST, false, false, () -> VERSIONS);
    }

    /** A body that each endpoint would take, in an order in which each can still find the roadmap. */
    private static Map<String, Object> bodies(UUID version) {
        Map<String, Object> bodies = new TreeMap<>((one, two) -> order(one).compareTo(order(two)));
        bodies.put("GET /api/roadmaps/{id}", "");
        bodies.put("PATCH /api/roadmaps/{id}", Map.of("title", "Taken"));
        bodies.put(REPORT, "");
        bodies.put("POST /api/roadmaps/{id}/enroll", Map.of("versionId", version, "startingLevel", "BEGINNER",
                "confirmedNodeKeys", List.of()));
        bodies.put("PUT /api/roadmaps/{id}/draft", Map.of("baseVersionId", version, "nodes",
                List.of(Map.of("key", "new:a", "title", "Mine", "tier", 1, "estimatedMinutes", 30, "requiredGoal",
                        true, "checklist", List.of(), "resources", List.of())), "edges", List.of()));
        bodies.put("DELETE /api/roadmaps/{id}", "");
        return bodies;
    }

    private static String order(String endpoint) {
        return (endpoint.startsWith("DELETE") ? "2" : endpoint.startsWith("PUT") ? "1" : "0") + endpoint;
    }

    private List<String> endpoints() {
        return endpoints.getHandlerMethods().keySet().stream()
                .flatMap(mapping -> mapping.getPatternValues().stream()
                        .filter(pattern -> pattern.startsWith("/api/roadmaps/{"))
                        .flatMap(pattern -> mapping.getMethodsCondition().getMethods().stream()
                                .map(method -> method + " " + pattern)))
                .toList();
    }

    private static HttpResponse<String> call(ApiClient client, Map.Entry<String, Object> endpoint, UUID roadmap)
            throws Exception {
        String[] parts = endpoint.getKey().split(" ");
        Object body = "".equals(endpoint.getValue()) ? null : endpoint.getValue();
        return client.send(parts[0], parts[1].replace("{id}", roadmap.toString()), body, client.csrfHeaders());
    }

    private String rows() {
        return jdbc.sql("SELECT to_jsonb(r)::text FROM roadmaps r UNION ALL SELECT to_jsonb(v)::text "
                + "FROM roadmap_versions v").query(String.class).list().toString();
    }
}
