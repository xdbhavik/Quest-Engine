package com.questengine.graph;

import static com.questengine.graph.TestGraphs.atTheLimits;
import static com.questengine.graph.TestGraphs.chain;
import static com.questengine.graph.TestGraphs.chainKey;
import static com.questengine.graph.TestGraphs.graph;
import static com.questengine.graph.TestGraphs.node;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class GraphLayersTest {

    @Test
    void anEmptyGraphHasNoLevels() {
        GraphLayers layers = GraphLayers.of(graph(List.of()));

        assertThat(layers.levels()).isEmpty();
        assertThat(layers.parallelGroups()).isEmpty();
        assertThat(layers.criticalPath().nodeKeys()).isEmpty();
    }

    @Test
    void aSingleNodeIsOnLevelZero() {
        GraphLayers layers = GraphLayers.of(graph(List.of(node("a"))));

        assertThat(layers.levels()).containsExactly(entry("a", 0));
        assertThat(layers.parallelGroups()).containsExactly(List.of("a"));
    }

    @Test
    void aDiamondHasThreeLevelsAndOneParallelPair() {
        GraphLayers layers = GraphLayers.of(graph(
                List.of(node("d"), node("c"), node("b"), node("a")), "c>d", "a>c", "b>d", "a>b"));

        assertThat(layers.levels()).containsExactly(entry("a", 0), entry("b", 1), entry("c", 1), entry("d", 2));
        assertThat(layers.parallelGroups()).containsExactly(List.of("a"), List.of("b", "c"), List.of("d"));
    }

    @Test
    void aNodeTakesTheLevelOfItsLongestChain() {
        GraphLayers layers = GraphLayers.of(graph(
                List.of(node("a"), node("b"), node("c"), node("d"), node("z")), "a>b", "b>c", "c>d", "a>d", "z>d"));

        assertThat(layers.parallelGroups())
                .containsExactly(List.of("a", "z"), List.of("b"), List.of("c"), List.of("d"));
    }

    @Test
    void resultsCannotBeChanged() {
        GraphLayers layers = GraphLayers.of(chain(2));

        assertThatThrownBy(() -> layers.levels().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> layers.parallelGroups().get(0).clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void structurallyInvalidGraphsAreRefused() {
        List<GraphNode> two = List.of(node("a"), node("b"));

        for (SkillGraph invalid : List.of(
                graph(two, "a>b", "b>a"),
                graph(two, "a>a"),
                graph(two, "a>x"),
                graph(two, "a>b", "a>b"),
                graph(List.of(node("a"), node("a"))))) {
            assertThatThrownBy(() -> GraphLayers.of(invalid)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    void graphsAtTheLimitsAreQuick() {
        assertThat(GraphLayers.of(chain(200)).parallelGroups()).hasSize(200);
        SkillGraph dense = atTheLimits();
        assertThat(dense.edges()).hasSize(1000);
        assertThat(GraphLayers.of(dense).levels()).containsEntry(chainKey(199), 199);
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void aVeryLongChainDoesNotOverflowTheStack() {
        GraphLayers layers = GraphLayers.of(chain(100_000));

        assertThat(layers.parallelGroups()).hasSize(100_000);
        assertThat(layers.criticalPath().totalMinutes()).isEqualTo(100_000);
    }
}
