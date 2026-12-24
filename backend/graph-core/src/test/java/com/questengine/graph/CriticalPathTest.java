package com.questengine.graph;

import static com.questengine.graph.TestGraphs.graph;
import static com.questengine.graph.TestGraphs.node;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import java.util.List;
import org.junit.jupiter.api.Test;

class CriticalPathTest {

    private static CriticalPath estimated(SkillGraph graph) {
        return CriticalPath.of(graph, GraphNode::estimatedMinutes);
    }

    /** a then either b (30) or c (10), then d. */
    private static final SkillGraph DIAMOND = graph(
            List.of(node("a", 10), node("b", 30), node("c", 10), node("d", 10)), "a>b", "a>c", "b>d", "c>d");

    @Test
    void thePathFollowsTheMostMinutesNotTheMostNodes() {
        CriticalPath path = estimated(graph(
                List.of(node("a", 5), node("b", 5), node("c", 5), node("long", 100)), "a>b", "b>c"));

        assertThat(path.nodeKeys()).containsExactly("long");
        assertThat(path.totalMinutes()).isEqualTo(100);
        assertThat(path.weights())
                .containsExactly(entry("a", 0.15), entry("b", 0.15), entry("c", 0.15), entry("long", 1.0));
    }

    @Test
    void weightsAreTheLongestPathThroughEachNode() {
        CriticalPath path = estimated(DIAMOND);

        assertThat(path.nodeKeys()).containsExactly("a", "b", "d");
        assertThat(path.totalMinutes()).isEqualTo(50);
        assertThat(path.weights())
                .containsExactly(entry("a", 1.0), entry("b", 1.0), entry("c", 0.6), entry("d", 1.0));
    }

    @Test
    void tiesTakeTheSmallestKeyAtTheStartAndAtEachStep() {
        CriticalPath path = estimated(graph(
                List.of(node("z"), node("y"), node("c"), node("b"), node("a")), "y>c", "y>b", "z>b", "a>c", "a>b"));

        assertThat(path.nodeKeys()).containsExactly("a", "b");
        assertThat(path.totalMinutes()).isEqualTo(20);
    }

    @Test
    void zeroMinutesEverywhereGivesZeroWeights() {
        CriticalPath path = estimated(graph(List.of(node("a", 0), node("b", 0)), "a>b"));

        assertThat(path.nodeKeys()).containsExactly("a", "b");
        assertThat(path.totalMinutes()).isZero();
        assertThat(path.weights()).containsExactly(entry("a", 0.0), entry("b", 0.0));
    }

    @Test
    void thePathStartsAtARootAndEndsAtAFinalNodeAcrossZeroMinuteNodes() {
        CriticalPath path = estimated(graph(List.of(node("z", 0), node("b", 5), node("c", 0)), "z>b", "b>c"));

        assertThat(path.nodeKeys()).containsExactly("z", "b", "c");
    }

    @Test
    void remainingMinutesChangeThePath() {
        CriticalPath path = CriticalPath.of(DIAMOND, node -> node.key().equals("b") ? 0 : node.estimatedMinutes());

        assertThat(path.nodeKeys()).containsExactly("a", "c", "d");
        assertThat(path.totalMinutes()).isEqualTo(30);
        assertThat(path.weights()).containsEntry("b", 20.0 / 30);
    }

    @Test
    void totalsLargerThanAnIntAreKept() {
        CriticalPath path = estimated(graph(
                List.of(node("a", Integer.MAX_VALUE), node("b", Integer.MAX_VALUE)), "a>b"));

        assertThat(path.totalMinutes()).isEqualTo(2L * Integer.MAX_VALUE);
    }

    @Test
    void negativeRemainingMinutesAreRefused() {
        assertThatThrownBy(() -> CriticalPath.of(DIAMOND, node -> -1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cyclicInputIsRefused() {
        assertThatThrownBy(() -> estimated(graph(List.of(node("a"), node("b")), "a>b", "b>a")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
