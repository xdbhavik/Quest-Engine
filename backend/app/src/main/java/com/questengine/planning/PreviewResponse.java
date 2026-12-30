package com.questengine.planning;

import com.questengine.blueprint.StartingLevel;
import com.questengine.blueprint.VersionView;
import com.questengine.progress.QuestStarts;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A plan that its owner can look at and then accept or reject (project plan, section 7, step 5).
 *
 * @param roadmapId     the hidden roadmap. Only a report of a shared plan takes it before the plan is accepted
 * @param schedule      the time the user had when they asked, to start from. What they accept with is what counts
 * @param fit           how the whole plan fits that time
 * @param linksVerified always false: nobody has opened the links of such a plan
 * @param healthNotice  what a plan about health must be shown with, in the words approved for it. Null for any other
 * @param disclaimer    the same, and also the plan's first step
 */
record PreviewResponse(
        UUID jobId,
        PlanOrigin source,
        Instant expiresAt,
        UUID roadmapId,
        String title,
        StartingLevel level,
        PlanCost cost,
        String language,
        Schedule schedule,
        QuestStarts.Fit fit,
        VersionView version,
        boolean linksVerified,
        String healthNotice,
        Disclaimer disclaimer) {

    record Schedule(Integer dailyMinutes, LocalDate targetDate) {
    }

    record Disclaimer(String title, String text) {
    }

    /** Spring logs answers through this. The plan must never reach a log. */
    @Override
    public String toString() {
        return "PreviewResponse[***]";
    }
}
