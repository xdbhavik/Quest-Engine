package com.questengine.progress;

import com.questengine.blueprint.RoadmapVersions;
import com.questengine.blueprint.VersionView;
import com.questengine.graph.CriticalPath;
import com.questengine.graph.DailyRanking;
import com.questengine.identity.CurrentUser;
import com.questengine.identity.Learners;
import com.questengine.identity.OwnerCheck;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The daily queue. It is worked out when it is read and nothing is stored. The read takes no lock and sees one state of
 * the database, so a change made meanwhile is either wholly in it or not at all.
 */
@Service
class DailyService {

    private final EnrollmentRepository enrollments;
    private final ProgressRepository progress;
    private final RoadmapVersions versions;
    private final Learners learners;
    private final CurrentUser currentUser;
    private final OwnerCheck owners;

    DailyService(EnrollmentRepository enrollments, ProgressRepository progress, RoadmapVersions versions,
            Learners learners, CurrentUser currentUser, OwnerCheck owners) {
        this.enrollments = enrollments;
        this.progress = progress;
        this.versions = versions;
        this.learners = learners;
        this.currentUser = currentUser;
        this.owners = owners;
    }

    /** The combined queue of every active enrollment, within the account's one budget (decision C2). */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    DailyQueue queue() {
        return combined();
    }

    /**
     * The combined queue filtered to one enrollment (project plan, section 12). The budget and the minutes are still the
     * account's, so this is never a queue of its own.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    DailyQueue queue(UUID enrollmentId) {
        owners.require(enrollments.find(enrollmentId), EnrollmentRepository.Owned::userId);
        DailyQueue all = combined();
        List<DailyQueue.Item> items = all.items().stream()
                .filter(item -> item.enrollmentId().equals(enrollmentId))
                .toList();
        DailyQueue.EmptyReason reason = null;
        if (items.isEmpty()) {
            if (!hasEligibleWork(enrollmentId)) {
                reason = DailyQueue.EmptyReason.NO_ELIGIBLE_WORK;
            } else {
                reason = all.remainingMinutes() == 0
                        ? DailyQueue.EmptyReason.BUDGET_SPENT
                        : DailyQueue.EmptyReason.NOT_IN_TODAYS_QUEUE;
            }
        }
        return new DailyQueue(all.date(), all.budgetMinutes(), all.spentMinutes(), all.remainingMinutes(), items,
                reason);
    }

    /** Whether an owned enrollment has work that could be queued. */
    private boolean hasEligibleWork(UUID enrollmentId) {
        return enrollments.active(currentUser.id()).stream().anyMatch(active -> active.id().equals(enrollmentId))
                && progress.nodes(enrollmentId).values().stream().anyMatch(DailyService::eligible);
    }

    private DailyQueue combined() {
        UUID userId = currentUser.id();
        Learners.Learner learner = learners.find(userId);
        List<Enrollment> active = enrollments.active(userId);
        Map<UUID, String> titles = versions.titles(active.stream().map(Enrollment::roadmapId).toList());

        List<DailyRanking.Candidate> candidates = new ArrayList<>();
        // The items as they would be with no session yet, found again by node and enrollment.
        Map<Key, DailyQueue.Item> found = new HashMap<>();
        for (Enrollment enrollment : active) {
            collect(enrollment, titles.get(enrollment.roadmapId()), learner, candidates, found);
        }

        long spent = progress.countedOn(userId, learner.today()).stream()
                .mapToLong(node -> WorkMinutes.spent(node, learner.today()))
                .sum();
        int remaining = (int) Math.max(0, learner.dailyBudgetMinutes() - spent);
        List<DailyQueue.Item> items = DailyRanking.fill(DailyRanking.rank(candidates), remaining).stream()
                .map(session -> {
                    DailyRanking.Candidate candidate = session.ranked().candidate();
                    DailyQueue.Item item = found.get(new Key(candidate.enrollmentId(), candidate.nodeKey()));
                    return new DailyQueue.Item(item.enrollmentId(), item.roadmapId(), item.roadmapTitle(),
                            item.nodeKey(), item.title(), item.state(), item.prerequisiteReopened(),
                            item.estimatedMinutes(), item.remainingMinutes(), session.minutes(), session.partial());
                })
                .toList();
        DailyQueue.EmptyReason reason = null;
        if (candidates.isEmpty()) {
            reason = DailyQueue.EmptyReason.NO_ELIGIBLE_WORK;
        } else if (items.isEmpty()) {
            reason = DailyQueue.EmptyReason.BUDGET_SPENT;
        }
        return new DailyQueue(learner.today(), learner.dailyBudgetMinutes(), spent, remaining, items, reason);
    }

    private record Key(String enrollmentId, String nodeKey) {
    }

    /** Adds the available and started nodes of one enrollment. */
    private void collect(Enrollment enrollment, String title, Learners.Learner learner,
            List<DailyRanking.Candidate> candidates, Map<Key, DailyQueue.Item> found) {
        Map<UUID, Transitions.Progress> states = progress.nodes(enrollment.id());
        if (states.values().stream().noneMatch(DailyService::eligible)) {
            return;
        }
        VersionView version = versions.read(enrollment.versionId());
        Set<UUID> ticked = progress.doneItems(enrollment.id());
        Set<UUID> done = new HashSet<>(enrollments.credits(enrollment.id()));
        states.forEach((key, node) -> {
            if (node.state() == NodeState.COMPLETED) {
                done.add(key);
            }
        });

        Map<String, VersionView.NodeView> nodes = version.nodes().stream()
                .collect(Collectors.toMap(node -> node.key().toString(), Function.identity()));
        CriticalPath path = CriticalPath.of(Placement.graph(version), node -> {
            VersionView.NodeView view = nodes.get(node.key());
            return done.contains(view.key()) ? 0 : WorkMinutes.remaining(view, ticked);
        });
        double urgency = Pacing.of(version, done, ticked, learner.today(), enrollment.targetDate(),
                enrollment.dailyMinutes(), learner.dailyBudgetMinutes()).urgency();

        for (VersionView.NodeView node : version.nodes()) {
            Transitions.Progress state = states.get(node.key());
            if (state == null || !eligible(state)) {
                continue;
            }
            int left = WorkMinutes.remaining(node, ticked);
            Key key = new Key(enrollment.id().toString(), node.key().toString());
            candidates.add(new DailyRanking.Candidate(key.nodeKey(), key.enrollmentId(), left,
                    path.weights().get(key.nodeKey()), urgency, state.state() == NodeState.IN_PROGRESS));
            found.put(key, new DailyQueue.Item(enrollment.id(), enrollment.roadmapId(), title, node.key(),
                    node.title(), state.state(), state.prerequisiteReopened(), node.estimatedMinutes(), left, 0,
                    false));
        }
    }

    private static boolean eligible(Transitions.Progress node) {
        return node.state() == NodeState.AVAILABLE || node.state() == NodeState.IN_PROGRESS;
    }
}
