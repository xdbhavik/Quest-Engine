package com.questengine.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class GraphRecordsTest {

    @Test
    void graphCopiesItsListsAndCannotBeChanged() {
        List<GraphNode> nodes = new ArrayList<>(List.of(new GraphNode("a", 10, true)));
        List<GraphEdge> edges = new ArrayList<>(List.of(new GraphEdge("a", "b")));
        SkillGraph graph = new SkillGraph(nodes, edges);

        nodes.clear();
        edges.clear();

        assertThat(graph.nodes()).hasSize(1);
        assertThat(graph.edges()).hasSize(1);
        assertThatThrownBy(() -> graph.nodes().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> graph.edges().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void nullKeysAreCallerBugs() {
        assertThatThrownBy(() -> new GraphNode(null, 10, true)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new GraphEdge(null, "b")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new GraphEdge("a", null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void negativeMinutesAreCallerBugs() {
        assertThatThrownBy(() -> new GraphNode("a", -1, true)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new GraphNode("a", 0, true).estimatedMinutes()).isZero();
    }

    @Test
    void limitsBelowOneAreRefused() {
        assertThatThrownBy(() -> new GraphLimits(0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GraphLimits(1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new GraphLimits(1, 1).maxNodes()).isEqualTo(1);
    }

    @Test
    void aMissingPrerequisiteModeMeansAll() {
        assertThat(new GraphNode("a", 1, false).prerequisiteMode()).isEqualTo("ALL");
        assertThat(new GraphNode("a", 1, false, null).prerequisiteMode()).isEqualTo("ALL");
    }
}
