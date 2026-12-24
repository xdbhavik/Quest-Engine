package com.questengine.shared.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.graph.GraphEdge;
import com.questengine.graph.GraphLimits;
import com.questengine.graph.GraphNode;
import com.questengine.graph.GraphValidator;
import com.questengine.graph.SkillGraph;
import com.questengine.graph.ValidationResult;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Graph failures have to fit the shared error envelope as {@code code}, {@code nodeKeys} and {@code message}. */
class GraphFailureEnvelopeTest {

    @Test
    void failuresSerializeInsideTheErrorEnvelope() {
        SkillGraph graph = new SkillGraph(List.of(new GraphNode("a", 10, true)), List.of(new GraphEdge("a", "a")));
        var invalid = (ValidationResult.Invalid) GraphValidator.validate(graph, new GraphLimits(200, 1000));

        ApiError error = new ApiError("INVALID_GRAPH", "The roadmap is not valid.",
                Map.of("failures", invalid.failures()));
        JsonNode failure = new ObjectMapper().valueToTree(error).at("/details/failures/0");

        assertThat(failure.fieldNames()).toIterable().containsExactly("code", "nodeKeys", "message");
        assertThat(failure.at("/code").asText()).isEqualTo("SELF_EDGE");
        assertThat(failure.at("/nodeKeys").size()).isEqualTo(1);
        assertThat(failure.at("/nodeKeys/0").asText()).isEqualTo("a");
        assertThat(failure.at("/message").asText()).isEqualTo("A node cannot be its own prerequisite.");
    }
}
