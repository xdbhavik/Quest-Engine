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

import java.util.List;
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
}
