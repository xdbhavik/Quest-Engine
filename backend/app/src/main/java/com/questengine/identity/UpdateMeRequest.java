package com.questengine.identity;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * The only settings a user may change. A field left out stays as it is, and any other field is refused when the body is
 * read.
 */
record UpdateMeRequest(
        @RegionTimezone String timezone,
        @Min(1) @Max(1440) Integer dailyBudgetMinutes) {
}
