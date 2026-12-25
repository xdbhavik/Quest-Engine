package com.questengine.progress;

import com.questengine.blueprint.VersionView;
import com.questengine.graph.GraphEdge;
import com.questengine.graph.GraphLayers;
import com.questengine.graph.GraphNode;
import com.questengine.graph.SkillGraph;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Spreads the work that is left across the learner's days (project plan, section 4.1). It is computed whenever it is
 * read, from nothing but its arguments, so a changed schedule follows the same rules. It only reports: a plan that does
 * not fit is never refused and never loses a node.
 */
final class Pacing {

    private Pacing() {
    }

    /** The day a node is finished when the work is done in order. */
    record Step(UUID nodeKey, LocalDate finishDate) {
    }

    /**
     * @param dailyMinutes     the minutes a day the plan assumes: the lower of the enrollment's and the account's
     * @param availableMinutes what there is up to and including the target date, null without one
     * @param shortfallMinutes the required minutes that do not fit before the target date, 0 if all do
     * @param finishDate       the day the last work is done, today if none is left
     * @param earliestDate     the earliest target date that would do, only when there is a shortfall and that date is
     *                         no further off than a target may be set
     * @param goalsThatFit     the required goals that would each fit on their own, only when there is a shortfall
     * @param schedule         every node still to do, in the order of the graph's levels and then of the keys
     */
    record Pace(
            int dailyMinutes,
            long requiredMinutes,
            Long availableMinutes,
            long shortfallMinutes,
            LocalDate finishDate,
            LocalDate earliestDate,
            List<UUID> goalsThatFit,
            List<Step> schedule) {

        /**
         * How pressing the target date is, from 0 to 1 (decision C13): the minutes required over the minutes there are.
         * 0 without a target date or with nothing left, 1 once the time has run out.
         */
        double urgency() {
            if (availableMinutes == null || requiredMinutes == 0) {
                return 0;
            }
            return availableMinutes == 0 ? 1 : Math.min(1, (double) requiredMinutes / availableMinutes);
        }
    }

    /**
     * @param done       the nodes completed or credited, which take no more time
     * @param ticked     the checklist items ticked off now, which reduce the work left in their nodes
     * @param today      the learner's local date. It and the target date both count as work days
     * @param targetDate null if the learner set none. It may be in the past
     */
    static Pace of(VersionView version, Set<UUID> done, Set<UUID> ticked, LocalDate today, LocalDate targetDate,
            int enrollmentMinutes, int accountMinutes) {
        int daily = Math.min(enrollmentMinutes, accountMinutes);
        Map<String, Integer> levels = GraphLayers.of(new SkillGraph(
                version.nodes().stream()
                        .map(node -> new GraphNode(node.key().toString(), node.estimatedMinutes(),
                                node.requiredGoal()))
                        .toList(),
                version.edges().stream()
                        .map(edge -> new GraphEdge(edge.from().toString(), edge.to().toString()))
                        .toList()))
                .levels();
        List<VersionView.NodeView> left = version.nodes().stream()
                .filter(node -> !done.contains(node.key()))
                .sorted(Comparator.<VersionView.NodeView>comparingInt(node -> levels.get(node.key().toString()))
                        .thenComparing(node -> node.key().toString()))
                .toList();

        Map<UUID, Integer> minutes = left.stream()
                .collect(Collectors.toMap(VersionView.NodeView::key, node -> WorkMinutes.remaining(node, ticked)));
        long required = 0;
        List<Step> schedule = new ArrayList<>();
        for (VersionView.NodeView node : left) {
            required += minutes.get(node.key());
            schedule.add(new Step(node.key(), dayOf(today, required, daily)));
        }
        LocalDate finish = required == 0 ? today : dayOf(today, required, daily);
        if (targetDate == null) {
            return new Pace(daily, required, null, 0, finish, null, List.of(), schedule);
        }
        long available = Math.max(0, ChronoUnit.DAYS.between(today, targetDate) + 1) * daily;
        long shortfall = Math.max(0, required - available);
        boolean offer = shortfall > 0 && !finish.isAfter(today.plusYears(EnrollmentService.MAX_TARGET_YEARS));
        return new Pace(daily, required, available, shortfall, finish, offer ? finish : null,
                shortfall == 0 ? List.of() : goalsWithin(version, left, minutes, available), schedule);
    }

    /** The day on which this many minutes of work, started today, are done. */
    private static LocalDate dayOf(LocalDate today, long minutes, int daily) {
        return today.plusDays((minutes - 1) / daily);
    }

    private static List<UUID> goalsWithin(VersionView version, List<VersionView.NodeView> left,
            Map<UUID, Integer> minutes, long available) {
        Map<UUID, List<UUID>> before = version.edges().stream()
                .collect(Collectors.groupingBy(VersionView.EdgeView::to,
                        Collectors.mapping(VersionView.EdgeView::from, Collectors.toList())));
        return left.stream()
                .filter(VersionView.NodeView::requiredGoal)
                .map(VersionView.NodeView::key)
                .filter(goal -> withPrerequisites(goal, before, minutes) <= available)
                .toList();
    }

    private static long withPrerequisites(UUID goal, Map<UUID, List<UUID>> before, Map<UUID, Integer> minutes) {
        Set<UUID> seen = new HashSet<>();
        Deque<UUID> open = new ArrayDeque<>(List.of(goal));
        long total = 0;
        while (!open.isEmpty()) {
            UUID key = open.pop();
            if (seen.add(key)) {
                total += minutes.getOrDefault(key, 0);
                open.addAll(before.getOrDefault(key, List.of()));
            }
        }
        return total;
    }
}
