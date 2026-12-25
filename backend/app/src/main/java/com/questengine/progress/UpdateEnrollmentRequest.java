package com.questengine.progress;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;

/**
 * A change of schedule, or abandoning. A field left out or null stays as it is.
 *
 * @param clearTargetDate true removes the target date
 * @param status          only {@code ABANDONED} can be asked for
 */
record UpdateEnrollmentRequest(
        @Min(1) @Max(1440) Integer dailyMinutes,
        LocalDate targetDate,
        Boolean clearTargetDate,
        EnrollmentStatus status) {
}
