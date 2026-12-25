package com.questengine.progress;

import com.questengine.blueprint.RoadmapVersions;
import com.questengine.blueprint.VersionView;
import com.questengine.gamification.ActivityLog;
import com.questengine.gamification.XpLedger;
import com.questengine.identity.CurrentUser;
import com.questengine.identity.Learners;
import com.questengine.identity.OwnerCheck;
import com.questengine.shared.error.ApiException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

    /** A task estimated at this many minutes or more counts towards a streak (project plan, section 9.2). */
    static final int QUALIFYING_MINUTES = 5;

    private final EnrollmentRepository enrollments;
    private final ProgressRepository progress;
    private final RoadmapVersions versions;
    private final Learners learners;
    private final CurrentUser currentUser;
    private final OwnerCheck owners;
    private final ActivityLog activity;
    private final XpLedger ledger;

    ProgressService(EnrollmentRepository enrollments, ProgressRepository progress, RoadmapVersions versions,
            Learners learners, CurrentUser currentUser, OwnerCheck owners, ActivityLog activity,
            XpLedger ledger) {
        this.enrollments = enrollments;
        this.progress = progress;
        this.versions = versions;
        this.learners = learners;
        this.currentUser = currentUser;
        this.owners = owners;
        this.activity = activity;
        this.ledger = ledger;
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
     * Completes a started node in one transaction (project plan, section 6.4): both rows are locked, the node is
     * completed, its XP is awarded on the first completion, the day's activity is recorded, what follows it is unlocked and the goals are checked. Completing a
     * completed node again succeeds and does nothing.
     */
    @Transactional
    ProgressChange complete(UUID enrollmentId, UUID nodeKey) {
        Target target = lock(enrollmentId, nodeKey);
        Enrollment enrollment = target.enrollment();
        Transitions.Progress before = target.nodes().get(nodeKey);
        if (before != null && before.state() == NodeState.COMPLETED) {
            return new ProgressChange(nodeKey, before.state(), before.prerequisiteReopened(), enrollment.status(),
                    enrollment.progressRevision(), List.of());
        }
        requireLive(enrollment);
        NodeState next = next(Transitions.Action.COMPLETE, target);

        // What follows is worked out before anything is written.
        Map<UUID, Transitions.Progress> nodes = new HashMap<>(target.nodes());
        nodes.put(nodeKey, new Transitions.Progress(next, before.prerequisiteReopened()));
        Map<UUID, Transitions.Progress> successors = Transitions.settle(Placement.graph(target.version()), nodeKey,
                nodes, target.credited());
        EnrollmentStatus status = goalsSatisfied(target.version(), nodes, target.credited())
                ? EnrollmentStatus.COMPLETED
                : enrollment.status();

        boolean first = progress.complete(enrollmentId, nodeKey, target.learner().today());
        // Bonuses are checked on every completion: a node done again can be what finishes its tier.
        int xp = award(target, first, nodes, status);
        if (xp > 0) {
            learners.addXp(currentUser.id(), xp);
        }
        if (first || xp > 0) {
            activity.record(currentUser.id(), target.learner().today(), first ? 1 : 0, xp,
                    first && target.node().estimatedMinutes() >= QUALIFYING_MINUTES);
        }
        progress.write(enrollmentId, successors);
        return new ProgressChange(nodeKey, next, before.prerequisiteReopened(), status,
                progress.revise(enrollmentId, status), changes(successors));
    }

    /**
     * Takes back a completion (decision C4). What the learner did stays recorded: the XP, the day's activity and the
     * date the node was counted on are kept, so completing it again counts for nothing. Reopening a goal makes a completed
     * enrollment active again, unless a newer enrollment of the roadmap is already live.
     */
    @Transactional
    ProgressChange reopen(UUID enrollmentId, UUID nodeKey) {
        Target target = lock(enrollmentId, nodeKey);
        Enrollment enrollment = target.enrollment();
        requireLive(enrollment);
        NodeState next = next(Transitions.Action.REOPEN, target);

        Map<UUID, Transitions.Progress> nodes = new HashMap<>(target.nodes());
        nodes.put(nodeKey, new Transitions.Progress(next, false));
        Map<UUID, Transitions.Progress> successors = Transitions.settle(Placement.graph(target.version()), nodeKey,
                nodes, target.credited());
        EnrollmentStatus status = goalsSatisfied(target.version(), nodes, target.credited())
                ? enrollment.status()
                : EnrollmentStatus.ACTIVE;
        // The user row is held, so no enrollment can start while this is decided.
        if (status != enrollment.status()) {
            enrollments.live(currentUser.id(), enrollment.roadmapId()).ifPresent(newer -> {
                throw ApiException.conflict("You have a newer enrollment in this roadmap.",
                        Map.of("enrollmentId", newer));
            });
        }

        progress.reopen(enrollmentId, nodeKey, next);
        progress.write(enrollmentId, successors);
        return new ProgressChange(nodeKey, next, false, status, progress.revise(enrollmentId, status),
                changes(successors));
    }

    /**
     * Ticks a checklist item off or clears it, on any node that is neither locked nor credited. Setting the value it
     * already has writes nothing. The first tick of an item long enough qualifies the day, once.
     */
    @Transactional
    ChecklistChange check(UUID enrollmentId, UUID itemKey, boolean done) {
        Learners.Learner learner = learners.lock(currentUser.id());
        Enrollment enrollment = owned(enrollmentId);
        VersionView version = versions.read(enrollment.versionId());
        VersionView.NodeView node = version.nodes().stream()
                .filter(candidate -> candidate.checklist().stream().anyMatch(item -> item.key().equals(itemKey)))
                .findFirst()
                .orElseThrow(ProgressService::missing);
        requireLive(enrollment);
        Transitions.Progress state = progress.nodes(enrollmentId).get(node.key());
        if (state == null || state.state() == NodeState.LOCKED) {
            throw ApiException.conflict("The node does not allow this in its present state.",
                    Map.of("state", state == null ? "CREDITED" : state.state().name()));
        }

        Optional<ProgressRepository.Item> before = progress.item(enrollmentId, node.key(), itemKey);
        if (done == before.map(ProgressRepository.Item::done).orElse(false)) {
            return new ChecklistChange(itemKey, node.key(), done, enrollment.progressRevision());
        }
        progress.check(enrollmentId, node.key(), itemKey, done, learner.today());
        boolean first = done && before.map(ProgressRepository.Item::countedOn).isEmpty();
        boolean longEnough = node.checklist().stream()
                .anyMatch(item -> item.key().equals(itemKey) && item.estimatedMinutes() >= QUALIFYING_MINUTES);
        if (first && longEnough) {
            activity.record(currentUser.id(), learner.today(), 0, 0, true);
        }
        return new ChecklistChange(itemKey, node.key(), done, progress.revise(enrollmentId, enrollment.status()));
    }

    /**
     * Records what this completion earns: the node's XP the first time, and the tier and roadmap bonuses it finishes.
     *
     * @param nodes  the progress once the node is completed
     * @param status the enrollment's status once the node is completed
     * @return the XP recorded now
     */
    private int award(Target target, boolean first, Map<UUID, Transitions.Progress> nodes, EnrollmentStatus status) {
        UUID user = currentUser.id();
        UUID enrollment = target.enrollment().id();
        VersionView.NodeView node = target.node();
        int xp = first ? ledger.node(user, enrollment, node.key(), node.xpValue()) : 0;
        if (tierCompleted(target.version(), node.tier(), nodes, target.credited())) {
            xp += ledger.tier(user, enrollment, node.key(), node.tier());
        }
        if (status == EnrollmentStatus.COMPLETED) {
            xp += ledger.roadmap(user, enrollment, node.key(), target.enrollment().roadmapId());
        }
        return xp;
    }

    /** Whether every node of a tier that placement did not credit is completed. */
    private static boolean tierCompleted(VersionView version, int tier, Map<UUID, Transitions.Progress> nodes,
            Set<UUID> credited) {
        return version.nodes().stream()
                .filter(node -> node.tier() == tier && !credited.contains(node.key()))
                .allMatch(node -> nodes.get(node.key()).state() == NodeState.COMPLETED);
    }

    private static List<ProgressChange.Node> changes(Map<UUID, Transitions.Progress> nodes) {
        return nodes.entrySet().stream()
                .map(node -> new ProgressChange.Node(node.getKey(), node.getValue().state(),
                        node.getValue().prerequisiteReopened()))
                .toList();
    }

    /** Whether every required goal is completed or credited. */
    private static boolean goalsSatisfied(VersionView version, Map<UUID, Transitions.Progress> nodes,
            Set<UUID> credited) {
        return version.nodes().stream()
                .filter(VersionView.NodeView::requiredGoal)
                .allMatch(goal -> credited.contains(goal.key())
                        || nodes.get(goal.key()).state() == NodeState.COMPLETED);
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
        Enrollment enrollment = owned(enrollmentId);
        VersionView version = versions.read(enrollment.versionId());
        VersionView.NodeView node = version.nodes().stream()
                .filter(candidate -> candidate.key().equals(nodeKey))
                .findFirst()
                .orElseThrow(ProgressService::missing);
        return new Target(learner, enrollment, version, node, progress.nodes(enrollmentId),
                enrollments.credits(enrollmentId));
    }

    /** The enrollment, locked. Lock the user row first. */
    private Enrollment owned(UUID enrollmentId) {
        return owners.require(enrollments.lock(enrollmentId), EnrollmentRepository.Owned::userId).enrollment();
    }

    private static ApiException missing() {
        return ApiException.notFound("The requested resource was not found.");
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
                progress.revise(target.enrollment().id(), status), List.of());
    }
}
