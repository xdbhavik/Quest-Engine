package com.questengine.progress;

import com.questengine.blueprint.RoadmapVersions;
import com.questengine.blueprint.VersionView;
import com.questengine.identity.CurrentUser;
import com.questengine.identity.Learners;
import com.questengine.identity.OwnerCheck;
import com.questengine.shared.error.ApiException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a learner does with the nodes of an enrollment. Every action locks the user row and then the enrollment row, so
 * that actions on one enrollment take turns and each sees what the one before wrote. A refusal writes nothing.
 */
@Service
class ProgressService {

    private final EnrollmentRepository enrollments;
    private final ProgressRepository progress;
    private final RoadmapVersions versions;
    private final Learners learners;
    private final CurrentUser currentUser;
    private final OwnerCheck owners;

    ProgressService(EnrollmentRepository enrollments, ProgressRepository progress, RoadmapVersions versions,
            Learners learners, CurrentUser currentUser, OwnerCheck owners) {
        this.enrollments = enrollments;
        this.progress = progress;
        this.versions = versions;
        this.learners = learners;
        this.currentUser = currentUser;
        this.owners = owners;
    }

    @Transactional
    ProgressChange start(UUID enrollmentId, UUID nodeKey) {
        Target target = lock(enrollmentId, nodeKey);
        requireLive(target.enrollment());
        NodeState next = next(Transitions.Action.START, target);
        progress.start(enrollmentId, nodeKey);
        return changed(target, next, false);
    }

    /** Gives up a started node. It goes back to locked if a prerequisite has since been reopened. */
    @Transactional
    ProgressChange abandon(UUID enrollmentId, UUID nodeKey) {
        Target target = lock(enrollmentId, nodeKey);
        requireLive(target.enrollment());
        NodeState next = next(Transitions.Action.ABANDON, target);
        progress.abandon(enrollmentId, nodeKey, next);
        return changed(target, next, false);
    }

    /**
     * The node an action is on, with everything locked.
     *
     * @param nodes    the progress of every node that is not credited
     * @param credited the nodes placement credited
     */
    private record Target(Learners.Learner learner, Enrollment enrollment, VersionView version,
            VersionView.NodeView node, Map<UUID, Transitions.Progress> nodes, Set<UUID> credited) {
    }

    /** A missing enrollment, another learner's and a node the pinned version does not have all answer 404. */
    private Target lock(UUID enrollmentId, UUID nodeKey) {
        Learners.Learner learner = learners.lock(currentUser.id());
        Enrollment enrollment = owners.require(enrollments.lock(enrollmentId), EnrollmentRepository.Owned::userId)
                .enrollment();
        VersionView version = versions.read(enrollment.versionId());
        VersionView.NodeView node = version.nodes().stream()
                .filter(candidate -> candidate.key().equals(nodeKey))
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("The requested resource was not found."));
        return new Target(learner, enrollment, version, node, progress.nodes(enrollmentId),
                enrollments.credits(enrollmentId));
    }

    /** A completed enrollment can still be worked on: its optional nodes are left, and its goals can be reopened. */
    private static void requireLive(Enrollment enrollment) {
        if (enrollment.status() != EnrollmentStatus.ACTIVE && enrollment.status() != EnrollmentStatus.COMPLETED) {
            throw ApiException.conflict("This enrollment can no longer be worked on.",
                    Map.of("status", enrollment.status()));
        }
    }

    /** Where the action leads, or a 409 naming the node's present state. */
    private static NodeState next(Transitions.Action action, Target target) {
        UUID key = target.node().key();
        Transitions.Progress node = target.nodes().get(key);
        boolean holds = Transitions.holds(Placement.graph(target.version()), key, target.nodes(), target.credited());
        return Transitions.next(action, node == null ? null : node.state(), holds)
                .orElseThrow(() -> ApiException.conflict("The node does not allow this in its present state.",
                        Map.of("state", node == null ? "CREDITED" : node.state().name())));
    }

    private ProgressChange changed(Target target, NodeState state, boolean prerequisiteReopened) {
        EnrollmentStatus status = target.enrollment().status();
        return new ProgressChange(target.node().key(), state, prerequisiteReopened, status,
                progress.revise(target.enrollment().id(), status));
    }
}
