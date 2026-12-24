package com.questengine.graph;

import java.util.List;

/** An unchanging copy of a graph's nodes and edges. It may be invalid: {@code GraphValidator} decides that. */
public record SkillGraph(List<GraphNode> nodes, List<GraphEdge> edges) {

    public SkillGraph {
        nodes = List.copyOf(nodes);
        edges = List.copyOf(edges);
    }
}
