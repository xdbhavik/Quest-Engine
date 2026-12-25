package com.questengine.progress;

import java.util.List;
import java.util.UUID;

/**
 * Where a node and its enrollment stand after an action on it.
 *
 * @param state   a {@link NodeState}
 * @param changed the other nodes this action changed
 */
record ProgressChange(
        UUID nodeKey,
        NodeState state,
        boolean prerequisiteReopened,
        EnrollmentStatus enrollmentStatus,
        long progressRevision,
        List<Node> changed) {

    record Node(UUID nodeKey, NodeState state, boolean prerequisiteReopened) {
    }
}
