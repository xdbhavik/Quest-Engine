package com.questengine.graph;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * The order of the work a learner can do today (project plan, section 6.3):
 * {@code 3 x criticalPathWeight + 2 x deadlineUrgency + 1 x inProgressBonus}, highest first. Ties go to the node with
 * fewer minutes left, then the smaller node key, then the smaller enrollment ID, so the same input always gives the same
 * order.
 */
public final class DailyRanking {

    /** Scores are compared to this many decimals, so that rounding error cannot order two equal ones. */
    private static final double PRECISION = 1_000_000;

    private DailyRanking() {
    }

    /**
     * One node that can be worked on.
     *
     * @param remainingMinutes the work left in it, at least 1
     * @param weight           its share of the longest path of its graph, from 0 to 1
     * @param urgency          how pressing its enrollment's target date is, from 0 to 1
     */
    public record Candidate(String nodeKey, String enrollmentId, int remainingMinutes, double weight, double urgency,
            boolean inProgress) {

        public Candidate {
            Objects.requireNonNull(nodeKey, "nodeKey");
            Objects.requireNonNull(enrollmentId, "enrollmentId");
            if (remainingMinutes < 1) {
                throw new IllegalArgumentException("remainingMinutes must be at least 1");
            }
            requireShare(weight, "weight");
            requireShare(urgency, "urgency");
        }

        private static void requireShare(double value, String name) {
            // Also refuses NaN.
            if (!(value >= 0 && value <= 1)) {
                throw new IllegalArgumentException(name + " must be from 0 to 1");
            }
        }
    }

    /** @param score rounded to six decimals */
    public record Ranked(Candidate candidate, double score) {
    }

    /**
     * @param minutes how long to work on it now
     * @param partial whether that is less than the work left, so the session does not finish the node
     */
    public record Session(Ranked ranked, int minutes, boolean partial) {
    }

    private static final Comparator<Ranked> ORDER = Comparator.comparingDouble(Ranked::score).reversed()
            .thenComparingInt((Ranked ranked) -> ranked.candidate().remainingMinutes())
            .thenComparing(ranked -> ranked.candidate().nodeKey())
            .thenComparing(ranked -> ranked.candidate().enrollmentId());

    public static List<Ranked> rank(Collection<Candidate> candidates) {
        return candidates.stream()
                .map(candidate -> new Ranked(candidate, score(candidate)))
                .sorted(ORDER)
                .toList();
    }

    /**
     * Fills the minutes left today. Each node in turn is taken whole if it still fits and passed over if not. If minutes
     * remain, the highest passed-over node is added last as a partial session for them.
     *
     * @param ranked  as {@link #rank} returns it
     * @param minutes what is left of the learner's budget
     */
    public static List<Session> fill(List<Ranked> ranked, int minutes) {
        if (minutes < 0) {
            throw new IllegalArgumentException("minutes must not be negative");
        }
        List<Session> sessions = new ArrayList<>();
        Ranked oversized = null;
        int left = minutes;
        for (Ranked next : ranked) {
            int needed = next.candidate().remainingMinutes();
            if (needed <= left) {
                sessions.add(new Session(next, needed, false));
                left -= needed;
            } else if (oversized == null) {
                oversized = next;
            }
        }
        // What was passed over needed more than was left then, and so more than is left now.
        if (left > 0 && oversized != null) {
            sessions.add(new Session(oversized, left, true));
        }
        return List.copyOf(sessions);
    }

    private static double score(Candidate candidate) {
        double score = 3 * candidate.weight() + 2 * candidate.urgency() + (candidate.inProgress() ? 1 : 0);
        return Math.round(score * PRECISION) / PRECISION;
    }
}
