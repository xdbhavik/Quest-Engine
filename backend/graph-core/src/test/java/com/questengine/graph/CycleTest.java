package com.questengine.graph;

import static com.questengine.graph.GraphFailureCode.CYCLE;
import static com.questengine.graph.TestGraphs.chain;
import static com.questengine.graph.TestGraphs.chainKey;
import static com.questengine.graph.TestGraphs.goal;
import static com.questengine.graph.TestGraphs.graph;
import static com.questengine.graph.TestGraphs.keys;
import static com.questengine.graph.TestGraphs.node;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class CycleTest {

    private static List<GraphNode> nodes(String... keys) {
        return java.util.Arrays.stream(keys).map(TestGraphs::node).toList();
    }

    @Test
    void twoNodesThatNeedEachOther() {
        assertThat(keys(graph(nodes("b", "a"), "a>b", "b>a"), CYCLE)).containsExactly(List.of("a", "b"));
    }

    @Test
    void aLongCycleNamesEveryNodeOnIt() {
        assertThat(keys(graph(nodes("e", "d", "c", "b", "a"), "a>b", "b>c", "c>d", "d>e", "e>a"), CYCLE))
                .containsExactly(List.of("a", "b", "c", "d", "e"));
    }

    @Test
    void separateCyclesAreSeparateFailuresInKeyOrder() {
        SkillGraph graph = graph(nodes("x", "y", "a", "b", "m", "n"),
                "y>x", "x>y", "n>m", "m>n", "b>a", "a>b");

        assertThat(keys(graph, CYCLE))
                .containsExactly(List.of("a", "b"), List.of("m", "n"), List.of("x", "y"));
    }

    @Test
    void cyclesThatShareANodeAreOneGroup() {
        assertThat(keys(graph(nodes("a", "b", "c"), "a>b", "b>a", "b>c", "c>b"), CYCLE))
                .containsExactly(List.of("a", "b", "c"));
    }

    @Test
    void aValidPartBesideACycleIsNotReported() {
        SkillGraph graph = graph(List.of(node("a"), node("b"), node("start"), goal("end")),
                "a>b", "b>a", "start>end");

        assertThat(keys(graph, CYCLE)).containsExactly(List.of("a", "b"));
    }

    @Test
    void nodesBeforeAndAfterACycleAreNotReported() {
        SkillGraph graph = graph(nodes("before", "a", "b", "after", "later"),
                "before>a", "a>b", "b>a", "b>after", "after>later");

        assertThat(keys(graph, CYCLE)).containsExactly(List.of("a", "b"));
    }

    @Test
    void aBridgeBetweenTwoCyclesIsNotReported() {
        SkillGraph graph = graph(nodes("a", "b", "bridge", "c", "d"),
                "a>b", "b>a", "b>bridge", "bridge>c", "c>d", "d>c");

        assertThat(keys(graph, CYCLE)).containsExactly(List.of("a", "b"), List.of("c", "d"));
    }

    @Test
    void anAcyclicGraphHasNoCycle() {
        ValidationResult result = GraphValidator.validate(
                graph(List.of(node("a"), node("b"), goal("c")), "a>b", "a>c", "b>c"), TestGraphs.DEFAULTS);

        assertThat(result).isInstanceOf(ValidationResult.Valid.class);
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void aVeryLongCycleDoesNotOverflowTheStack() {
        SkillGraph chain = chain(100_000);
        List<GraphEdge> edges = new ArrayList<>(chain.edges());
        edges.add(new GraphEdge(chainKey(99_999), chainKey(0)));

        List<List<String>> cycles = keys(new SkillGraph(chain.nodes(), edges), CYCLE);

        assertThat(cycles).hasSize(1);
        assertThat(cycles.get(0)).hasSize(100_000);
    }
}
