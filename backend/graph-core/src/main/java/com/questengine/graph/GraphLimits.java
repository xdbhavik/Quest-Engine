package com.questengine.graph;

/** The largest graph the caller accepts. The caller supplies the values, so the core has no defaults. */
public record GraphLimits(int maxNodes, int maxEdges) {

    public GraphLimits {
        if (maxNodes < 1 || maxEdges < 1) {
            throw new IllegalArgumentException("Graph limits must be at least 1");
        }
    }
}
