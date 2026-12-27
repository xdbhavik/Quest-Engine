package com.questengine.progress;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.questengine.blueprint.Position;
import com.questengine.blueprint.VersionView;
import java.util.List;
import java.util.UUID;

/**
 * An enrollment with its pinned version, the learner's state of every node and how the work left spreads over their
 * days.
 *
 * @param criticalPath the unfinished nodes of the chain with the most minutes left, first to last; empty when no work
 *                     is left
 */
record EnrollmentDetail(
        @JsonUnwrapped Enrollment enrollment,
        String title,
        int versionNo,
        Pacing.Pace pace,
        List<Node> nodes,
        List<VersionView.EdgeView> edges,
        List<UUID> criticalPath) {

    /**
     * @param state     a {@link NodeState}, or {@code CREDITED} for a node placement credited
     * @param prerequisiteReopened whether a started or completed node no longer has all its prerequisites
     * @param resources those within the learner's limits, best level first
     */
    record Node(
            UUID key,
            String title,
            String description,
            int tier,
            int estimatedMinutes,
            boolean requiredGoal,
            Position position,
            int xpValue,
            String state,
            boolean prerequisiteReopened,
            List<Item> checklist,
            ResourceFit resourceFit,
            List<VersionView.ResourceView> resources) {
    }

    record Item(UUID key, String label, int estimatedMinutes, boolean done) {
    }
}
