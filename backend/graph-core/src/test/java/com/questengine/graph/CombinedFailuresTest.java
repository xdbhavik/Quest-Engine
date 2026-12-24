package com.questengine.graph;

import static com.questengine.graph.GraphFailureCode.CYCLE;
import static com.questengine.graph.GraphFailureCode.DUPLICATE_EDGE;
import static com.questengine.graph.GraphFailureCode.DUPLICATE_NODE_KEY;
import static com.questengine.graph.GraphFailureCode.MISSING_ENDPOINT;
import static com.questengine.graph.GraphFailureCode.NO_PATH_TO_GOAL;
import static com.questengine.graph.GraphFailureCode.SELF_EDGE;
import static com.questengine.graph.GraphFailureCode.TOO_MANY_EDGES;
import static com.questengine.graph.GraphFailureCode.TOO_MANY_NODES;
import static com.questengine.graph.GraphFailureCode.UNSUPPORTED_PREREQUISITE_MODE;
import static com.questengine.graph.TestGraphs.edges;
import static com.questengine.graph.TestGraphs.failures;
import static com.questengine.graph.TestGraphs.goal;
import static com.questengine.graph.TestGraphs.node;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class CombinedFailuresTest {

    private static final GraphLimits SMALL = new GraphLimits(5, 5);

    /** Keys no message would contain by chance, breaking every gate that can be broken alongside a terminal goal. */
    private static final List<GraphNode> NODES = List.of(
            node("qz-one"), node("qz-two"), node("qz-stuck"), goal("qz-goal"), goal("qz-goal"),
            new GraphNode("qz-any", 10, false, "ANY"));

    private static final List<GraphEdge> EDGES = edges(
            "qz-one>qz-two", "qz-two>qz-one", "qz-any>qz-goal", "qz-any>qz-goal", "qz-any>qz-stuck",
            "qz-gone>qz-goal", "qz-goal>qz-lost", "qz-goal>qz-goal");

    @Test
    void everyFailureIsReturnedTogetherInAFixedOrder() {
        assertThat(failures(new SkillGraph(NODES, EDGES), SMALL))
                .extracting(GraphFailure::code, GraphFailure::nodeKeys)
                .containsExactly(
                        tuple(CYCLE, List.of("qz-one", "qz-two")),
                        tuple(NO_PATH_TO_GOAL, List.of("qz-one", "qz-stuck", "qz-two")),
                        tuple(MISSING_ENDPOINT, List.of("qz-goal", "qz-lost")),
                        tuple(MISSING_ENDPOINT, List.of("qz-gone", "qz-goal")),
                        tuple(DUPLICATE_EDGE, List.of("qz-any", "qz-goal")),
                        tuple(SELF_EDGE, List.of("qz-goal")),
                        tuple(DUPLICATE_NODE_KEY, List.of("qz-goal")),
                        tuple(UNSUPPORTED_PREREQUISITE_MODE, List.of("qz-any")),
                        tuple(TOO_MANY_NODES, List.of()),
                        tuple(TOO_MANY_EDGES, List.of()));
    }

    @Test
    void inputOrderChangesNothing() {
        List<GraphFailure> expected = failures(new SkillGraph(NODES, EDGES), SMALL);
        Random random = new Random(1);

        for (int i = 0; i < 50; i++) {
            List<GraphNode> nodes = new ArrayList<>(NODES);
            List<GraphEdge> links = new ArrayList<>(EDGES);
            Collections.shuffle(nodes, random);
            Collections.shuffle(links, random);
            assertThat(failures(new SkillGraph(nodes, links), SMALL)).isEqualTo(expected);
        }
    }

    @Test
    void messagesNeverContainNodeKeys() {
        assertThat(failures(new SkillGraph(NODES, EDGES), SMALL))
                .allSatisfy(failure -> assertThat(failure.message()).isNotBlank().doesNotContain("qz-"));
    }
}
