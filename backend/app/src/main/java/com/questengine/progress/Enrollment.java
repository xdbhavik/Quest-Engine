package com.questengine.progress;

import com.questengine.blueprint.StartingLevel;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One learner's run through one pinned version.
 *
 * @param healthNotice what a plan about health must always be shown with, in the words that were approved when it was
 *                     made. Null for any other
 */
record Enrollment(
        UUID id,
        UUID roadmapId,
        UUID versionId,
        EnrollmentStatus status,
        PlanSource planSource,
        StartingLevel startingLevel,
        LocalDate targetDate,
        int dailyMinutes,
        boolean freeOnly,
        String language,
        long progressRevision,
        Instant startedAt,
        String healthNotice) {
}
