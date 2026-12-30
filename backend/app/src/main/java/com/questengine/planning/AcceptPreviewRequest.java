package com.questengine.planning;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;

/**
 * The whole schedule to start with, whatever was asked for before: a value that is left out is none, not the earlier one.
 *
 * @param dailyMinutes null takes the account's daily budget
 * @param targetDate   null for none
 */
record AcceptPreviewRequest(@Min(1) @Max(1440) Integer dailyMinutes, LocalDate targetDate) {

    /** Spring logs request bodies through this. What a user sends must never reach a log. */
    @Override
    public String toString() {
        return "AcceptPreviewRequest[***]";
    }
}
