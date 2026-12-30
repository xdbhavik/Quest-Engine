package com.questengine.progress;

import com.questengine.blueprint.VersionView;
import com.questengine.identity.Learners;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** What another module needs of enrollments to offer a plan and to start it (package 2.6). */
@Component
public class QuestStarts {

    /**
     * How a whole plan fits a schedule, by the rules of an enrollment.
     *
     * @param dailyMinutes     the minutes a day it is worked out with: the lower of the schedule's and the account's
     * @param availableMinutes what there is up to and including the target date, null without one
     * @param shortfallMinutes the minutes that do not fit before the target date, 0 if all do
     * @param earliestDate     the earliest target date that would do, only when there is a shortfall and that date is not
     *                         too far off to be set
     */
    public record Fit(int dailyMinutes, long requiredMinutes, Long availableMinutes, long shortfallMinutes,
            LocalDate finishDate, LocalDate earliestDate) {
    }

    private final Learners learners;

    QuestStarts(Learners learners) {
        this.learners = learners;
    }

    /**
     * How the plan would fit if the user started it today. Nothing is stored.
     *
     * @param dailyMinutes null for the account's daily budget
     * @param targetDate   null for none. It may be in the past
     */
    public Fit fit(UUID userId, VersionView version, Integer dailyMinutes, LocalDate targetDate) {
        Learners.Learner learner = learners.find(userId);
        int account = learner.dailyBudgetMinutes();
        Pacing.Pace pace = Pacing.of(version, Set.of(), Set.of(), learner.today(), targetDate,
                dailyMinutes == null ? account : dailyMinutes, account);
        return new Fit(pace.dailyMinutes(), pace.requiredMinutes(), pace.availableMinutes(), pace.shortfallMinutes(),
                pace.finishDate(), pace.earliestDate());
    }
}
