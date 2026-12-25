package com.questengine.progress;

import java.util.UUID;

/**
 * Where a node and its enrollment stand after an action on it.
 *
 * @param state a {@link NodeState}
 */
record ProgressChange(
        UUID nodeKey,
        NodeState state,
        boolean prerequisiteReopened,
        EnrollmentStatus enrollmentStatus,
        long progressRevision) {
}
