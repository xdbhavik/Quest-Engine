package com.questengine.progress;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What a learner can do today, best first (project plan, section 6.3).
 *
 * @param date             the learner's local date
 * @param budgetMinutes    the account's minutes a day, shared by all enrollments
 * @param spentMinutes     the estimated minutes of the work already done on that date
 * @param remainingMinutes what is left of the budget, never below 0
 * @param items            the sessions, with a partial one last if there is one
 * @param emptyReason      why there are no items, null if there are some
 */
record DailyQueue(
        LocalDate date,
        int budgetMinutes,
        long spentMinutes,
        int remainingMinutes,
        List<Item> items,
        EmptyReason emptyReason) {

    enum EmptyReason {
        NO_ELIGIBLE_WORK,
        BUDGET_SPENT,
        /** Only for one enrollment's view: it has work and there are minutes left, but other work took them. */
        NOT_IN_TODAYS_QUEUE
    }

    /**
     * @param prerequisiteReopened whether a started node no longer has all its prerequisites
     * @param remainingMinutes     the work left in the node
     * @param minutes              how long to work on it today
     * @param partial              whether the session is too short to finish the node
     */
    record Item(
            UUID enrollmentId,
            UUID roadmapId,
            String roadmapTitle,
            UUID nodeKey,
            String title,
            NodeState state,
            boolean prerequisiteReopened,
            int estimatedMinutes,
            int remainingMinutes,
            int minutes,
            boolean partial) {
    }
}
