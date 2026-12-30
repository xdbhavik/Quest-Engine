package com.questengine.progress;

import com.questengine.blueprint.StartingLevel;
import com.questengine.blueprint.VersionView;
import com.questengine.identity.Learners;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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

    /**
     * A plan that its owner has accepted.
     *
     * @param cached       whether it is a copy of a shared plan rather than one written for them
     * @param dailyMinutes null for the account's daily budget
     * @param targetDate   null for none
     * @param healthNotice what it must always be shown with, or null if it is not about health
     */
    public record Accepted(UUID roadmapId, UUID versionId, boolean cached, StartingLevel level, boolean freeOnly,
            String language, Integer dailyMinutes, LocalDate targetDate, String healthNotice) {
    }

    private final Learners learners;
    private final EnrollmentService enrollments;

    QuestStarts(Learners learners, EnrollmentService enrollments) {
        this.learners = learners;
        this.enrollments = enrollments;
    }

    /**
     * Starts it, as {@code POST /api/roadmaps/{id}/enroll} does with any other roadmap. The caller has shown that it is
     * this user's and holds the user row and then the roadmap.
     *
     * @return the enrollment's ID
     * @throws com.questengine.shared.error.ApiException a 400 if the target date is past or too far off
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID start(UUID userId, Accepted plan) {
        return enrollments.startAccepted(userId, plan.roadmapId(),
                plan.cached() ? PlanSource.CACHED : PlanSource.GENERATED,
                new EnrollRequest(plan.versionId(), plan.level(), List.of(), plan.dailyMinutes(), plan.targetDate(),
                        plan.freeOnly(), plan.language()),
                plan.healthNotice()).id();
    }

    /**
     * Refuses a date that no quest can be started with, before anything is spent on a plan for it.
     *
     * @param target null for none
     * @throws com.questengine.shared.error.ApiException a 400 if it is past or too far off
     */
    public void requireUsableTarget(LocalDate target, LocalDate today) {
        EnrollmentService.requireUsableTarget(target, today);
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
