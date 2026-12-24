package com.questengine.graph;

import static com.questengine.graph.GraphFailureCode.TOO_MANY_EDGES;
import static com.questengine.graph.GraphFailureCode.TOO_MANY_NODES;
import static com.questengine.graph.TestGraphs.DEFAULTS;
import static com.questengine.graph.TestGraphs.atTheLimits;
import static com.questengine.graph.TestGraphs.chain;
import static com.questengine.graph.TestGraphs.chainKey;
import static com.questengine.graph.TestGraphs.failures;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class LimitTest {

    private static SkillGraph withOneMoreEdge(SkillGraph graph) {
        List<GraphEdge> edges = new ArrayList<>(graph.edges());
        // No step in atTheLimits reaches from the first node to the last.
        edges.add(new GraphEdge(chainKey(0), chainKey(199)));
        return new SkillGraph(graph.nodes(), edges);
    }

    @Test
    void twoHundredNodesAndAThousandEdgesPass() {
        assertThat(atTheLimits().nodes()).hasSize(200);
        assertThat(atTheLimits().edges()).hasSize(1000);
        assertThat(GraphValidator.validate(atTheLimits(), DEFAULTS)).isInstanceOf(ValidationResult.Valid.class);
    }

    @Test
    void oneNodeTooManyFails() {
        assertThat(failures(chain(201))).containsExactly(
                new GraphFailure(TOO_MANY_NODES, List.of(), "A roadmap can have at most 200 nodes."));
    }

    @Test
    void oneEdgeTooManyFails() {
        assertThat(failures(withOneMoreEdge(atTheLimits()))).containsExactly(
                new GraphFailure(TOO_MANY_EDGES, List.of(), "A roadmap can have at most 1000 links."));
    }

    @Test
    void bothLimitsAreReportedTogether() {
        assertThat(failures(chain(201), new GraphLimits(200, 199))).extracting(GraphFailure::code)
                .containsExactly(TOO_MANY_NODES, TOO_MANY_EDGES);
    }

    @Test
    void theCallersLimitsAreUsed() {
        assertThat(GraphValidator.validate(chain(3), new GraphLimits(3, 2)))
                .isInstanceOf(ValidationResult.Valid.class);
        assertThat(failures(chain(3), new GraphLimits(2, 1))).extracting(GraphFailure::message)
                .containsExactly("A roadmap can have at most 2 nodes.", "A roadmap can have at most 1 links.");
        assertThat(GraphValidator.validate(chain(201), new GraphLimits(201, 200)))
                .isInstanceOf(ValidationResult.Valid.class);
    }
}
