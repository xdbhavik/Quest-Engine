package com.questengine.blueprint;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.graph.GraphEdge;
import com.questengine.graph.GraphFailureCode;
import com.questengine.graph.GraphLimits;
import com.questengine.graph.GraphNode;
import com.questengine.graph.GraphValidator;
import com.questengine.graph.SkillGraph;
import com.questengine.graph.ValidationResult;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.FileSystemResource;

/**
 * The cases that the server's gates and the browser's copy of them (frontend/src/editor/gates.ts) must both answer the
 * same way. Its Vitest test reads the same file.
 */
class GraphCasesTest {

    private static final JsonNode FILE = read();

    static Stream<String> names() {
        return cases().stream().map(c -> c.get("name").asText());
    }

    @ParameterizedTest
    @MethodSource("names")
    void theServerAnswersAsTheFileSays(String name) {
        JsonNode testCase = cases().stream().filter(c -> c.get("name").asText().equals(name)).findFirst().orElseThrow();
        List<GraphNode> nodes = new ArrayList<>();
        testCase.get("nodes").forEach(node -> nodes.add(new GraphNode(node.get("key").asText(), 30,
                node.get("requiredGoal").asBoolean(), node.path("prerequisiteMode").asText(null))));
        List<GraphEdge> edges = new ArrayList<>();
        testCase.get("edges").forEach(edge -> edges.add(new GraphEdge(edge.get(0).asText(), edge.get(1).asText())));
        JsonNode limits = testCase.has("limits") ? testCase.get("limits") : FILE.get("limits");

        ValidationResult result = GraphValidator.validate(new SkillGraph(nodes, edges),
                new GraphLimits(limits.get("maxNodes").asInt(), limits.get("maxEdges").asInt()));

        List<String> found = result instanceof ValidationResult.Invalid invalid
                ? invalid.failures().stream()
                        .map(f -> f.code() + " " + f.nodeKeys() + " " + f.message())
                        .toList()
                : List.of();
        List<String> expected = new ArrayList<>();
        testCase.get("failures").forEach(failure -> {
            List<String> keys = new ArrayList<>();
            failure.get("nodeKeys").forEach(key -> keys.add(key.asText()));
            expected.add(failure.get("code").asText() + " " + keys + " " + failure.get("message").asText());
        });
        assertThat(found).containsExactlyElementsOf(expected);
    }

    @Test
    void everyFailureCodeHasACase() {
        Set<GraphFailureCode> covered = EnumSet.noneOf(GraphFailureCode.class);
        cases().forEach(c -> c.get("failures")
                .forEach(failure -> covered.add(GraphFailureCode.valueOf(failure.get("code").asText()))));

        assertThat(covered).containsExactlyInAnyOrder(GraphFailureCode.values());
    }

    @Test
    void theLimitsInTheFileAreTheConfiguredOnes() throws IOException {
        var settings = new YamlPropertySourceLoader()
                .load("main", new FileSystemResource("src/main/resources/application.yml")).getFirst();

        assertThat(settings.getProperty("quest-engine.graph.max-nodes"))
                .isEqualTo(FILE.at("/limits/maxNodes").asInt());
        assertThat(settings.getProperty("quest-engine.graph.max-edges"))
                .isEqualTo(FILE.at("/limits/maxEdges").asInt());
    }

    private static List<JsonNode> cases() {
        List<JsonNode> cases = new ArrayList<>();
        FILE.get("cases").forEach(cases::add);
        return cases;
    }

    private static JsonNode read() {
        try (InputStream in = GraphCasesTest.class.getResourceAsStream("/graph-cases.json")) {
            return new ObjectMapper().readTree(in);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
