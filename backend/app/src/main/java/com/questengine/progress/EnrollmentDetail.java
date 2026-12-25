package com.questengine.progress;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.questengine.blueprint.Position;
import com.questengine.blueprint.VersionView;
import java.util.List;
import java.util.UUID;

/**
 * An enrollment with its pinned version, the learner's state of every node and how the work left spreads over their
 * days.
 */
record EnrollmentDetail(
        @JsonUnwrapped Enrollment enrollment,
        String title,
        int versionNo,
        Pacing.Pace pace,
        List<Node> nodes,
        List<VersionView.EdgeView> edges) {

    /**
     * @param state     a {@link NodeState}, or {@code CREDITED} for a node placement credited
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
            List<VersionView.ChecklistView> checklist,
            ResourceFit resourceFit,
            List<VersionView.ResourceView> resources) {
    }
}
