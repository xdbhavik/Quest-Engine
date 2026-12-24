package com.questengine.graph;

import java.util.Objects;

/** A prerequisite link between two node keys: {@code from} must be finished before {@code to}. */
public record GraphEdge(String from, String to) {

    public GraphEdge {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
    }
}
