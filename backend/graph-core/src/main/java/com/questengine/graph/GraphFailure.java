package com.questengine.graph;

import java.util.List;
import java.util.Objects;

/**
 * One reason a graph was refused, in the shape of project plan section 6.1.
 *
 * @param nodeKeys the nodes the editor should highlight; may be empty
 * @param message  safe to show a user: fixed text, never text taken from the graph
 */
public record GraphFailure(GraphFailureCode code, List<String> nodeKeys, String message) {

    public GraphFailure {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
        nodeKeys = List.copyOf(nodeKeys);
    }
}
