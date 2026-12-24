package com.questengine.graph;

import static com.questengine.graph.GraphFailureCode.DUPLICATE_EDGE;
import static com.questengine.graph.GraphFailureCode.DUPLICATE_NODE_KEY;
import static com.questengine.graph.GraphFailureCode.MISSING_ENDPOINT;
import static com.questengine.graph.GraphFailureCode.NO_PATH_TO_GOAL;
import static com.questengine.graph.GraphFailureCode.NO_TERMINAL_GOAL;
import static com.questengine.graph.GraphFailureCode.SELF_EDGE;
import static com.questengine.graph.TestGraphs.DEFAULTS;
import static com.questengine.graph.TestGraphs.failures;
import static com.questengine.graph.TestGraphs.goal;
import static com.questengine.graph.TestGraphs.graph;
import static com.questengine.graph.TestGraphs.keys;
import static com.questengine.graph.TestGraphs.node;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class GoalAndEdgeTest {

    private static void assertValid(SkillGraph graph) {
        assertThat(GraphValidator.validate(graph, DEFAULTS)).isInstanceOf(ValidationResult.Valid.class);
    }

    private static List<GraphFailureCode> codes(SkillGraph graph) {
        return failures(graph).stream().map(GraphFailure::code).toList();
    }

    @Test
    void anEmptyGraphHasNoGoal() {
        SkillGraph empty = graph(List.of());

        assertThat(codes(empty)).containsExactly(NO_TERMINAL_GOAL);
        assertThat(keys(empty, NO_TERMINAL_GOAL)).containsExactly(List.of());
    }

    @Test
    void withNoGoalTheFinalNodesAreNamedAndNoPathIsNotAlsoReported() {
        SkillGraph graph = graph(List.of(node("a"), node("c"), node("b")), "a>b", "a>c");

        assertThat(codes(graph)).containsExactly(NO_TERMINAL_GOAL);
        assertThat(keys(graph, NO_TERMINAL_GOAL)).containsExactly(List.of("b", "c"));
    }

    @Test
    void aGoalWithSomethingAfterItIsNotTerminal() {
        SkillGraph graph = graph(List.of(goal("a"), node("b")), "a>b");

        assertThat(codes(graph)).containsExactly(NO_TERMINAL_GOAL);
        assertThat(keys(graph, NO_TERMINAL_GOAL)).containsExactly(List.of("b"));
    }

    @Test
    void anEarlierGoalThatLeadsToAFinalGoalIsAllowed() {
        assertValid(graph(List.of(goal("a"), goal("b")), "a>b"));
    }

    @Test
    void aDeadEndNodeLeadsToNoGoal() {
        SkillGraph graph = graph(List.of(node("a"), goal("end"), node("dead")), "a>end", "a>dead");

        assertThat(codes(graph)).containsExactly(NO_PATH_TO_GOAL);
        assertThat(keys(graph, NO_PATH_TO_GOAL)).containsExactly(List.of("dead"));
    }

    @Test
    void unconnectedPartsPassWhenEachLeadsToAGoal() {
        assertValid(graph(List.of(node("a"), goal("b"), node("c"), goal("d"), goal("alone")), "a>b", "c>d"));
    }

    @Test
    void anUnconnectedPartWithNoGoalFails() {
        SkillGraph graph = graph(List.of(node("a"), goal("b"), node("d"), node("c")), "a>b", "c>d");

        assertThat(keys(graph, NO_PATH_TO_GOAL)).containsExactly(List.of("c", "d"));
    }

    @Test
    void linksToAndFromMissingNodesAreRefused() {
        SkillGraph graph = graph(List.of(goal("a")), "a>gone", "lost>a", "x>y");

        assertThat(keys(graph, MISSING_ENDPOINT))
                .containsExactly(List.of("a", "gone"), List.of("lost", "a"), List.of("x", "y"));
        assertThat(codes(graph)).containsOnly(MISSING_ENDPOINT);
    }

    @Test
    void aSelfEdgeIsNotReportedAsACycle() {
        SkillGraph graph = graph(List.of(goal("a")), "a>a");

        assertThat(codes(graph)).containsExactly(SELF_EDGE);
        assertThat(keys(graph, SELF_EDGE)).containsExactly(List.of("a"));
    }

    @Test
    void aRepeatedLinkIsReportedOnce() {
        SkillGraph graph = graph(List.of(node("a"), goal("b")), "a>b", "a>b", "a>b");

        assertThat(codes(graph)).containsExactly(DUPLICATE_EDGE);
        assertThat(keys(graph, DUPLICATE_EDGE)).containsExactly(List.of("a", "b"));
    }

    @Test
    void repeatedNodeKeysAreNamedTogether() {
        SkillGraph graph = graph(List.of(goal("b"), goal("a"), goal("b"), goal("a"), goal("a"), goal("c")));

        assertThat(codes(graph)).containsExactly(DUPLICATE_NODE_KEY);
        assertThat(keys(graph, DUPLICATE_NODE_KEY)).containsExactly(List.of("a", "b"));
    }

    /**
     * "Aa" and "BB" have the same hash, so every key built from nine of them does too, and so does every link between
     * those keys. Hashing links that cannot be compared then takes quadratic time.
     */
    @Test
    void manyLinksWithTheSameHashStayQuick() {
        List<String> keys = IntStream.range(0, 284)
                .mapToObj(i -> IntStream.range(0, 9)
                        .mapToObj(bit -> (i >> bit & 1) == 0 ? "Aa" : "BB")
                        .collect(Collectors.joining()))
                .toList();
        List<GraphEdge> links = new ArrayList<>();
        for (String from : keys.subList(0, 142)) {
            for (String to : keys.subList(142, 284)) {
                links.add(new GraphEdge(from, to));
            }
        }
        assertThat(links).hasSize(20_164).extracting(GraphEdge::hashCode).containsOnly(links.get(0).hashCode());
        SkillGraph graph = new SkillGraph(keys.stream().map(TestGraphs::goal).toList(), links);

        List<GraphFailure> failures = assertTimeoutPreemptively(Duration.ofSeconds(2),
                () -> failures(graph, new GraphLimits(284, 1000)),
                "Validating links with colliding hashes is too slow: is a hashed collection holding GraphEdge?");

        assertThat(failures).extracting(GraphFailure::code).containsExactly(GraphFailureCode.TOO_MANY_EDGES);
    }
}
