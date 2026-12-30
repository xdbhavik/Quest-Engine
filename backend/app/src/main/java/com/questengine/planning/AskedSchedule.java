package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.DateTimeException;
import java.time.LocalDate;

/**
 * The time that a user had when they asked for a plan. It is kept beside the request in the job's input and is not part
 * of {@link PlanRequest}, so it reaches no model and changes no plan. It only fills in the preview: what counts is what
 * the user sends when they accept.
 *
 * @param dailyMinutes null for the account's daily budget
 * @param targetDate   null for none
 */
record AskedSchedule(Integer dailyMinutes, LocalDate targetDate) {

    private static final String FIELD = "schedule";

    /** Adds it to a job's input. */
    void write(ObjectNode input) {
        input.putObject(FIELD).put("dailyMinutes", dailyMinutes)
                .put("targetDate", targetDate == null ? null : targetDate.toString());
    }

    /** Without what is not there or cannot be read. */
    static AskedSchedule read(JsonNode input) {
        JsonNode schedule = input.path(FIELD);
        JsonNode minutes = schedule.path("dailyMinutes");
        LocalDate date = null;
        try {
            date = schedule.path("targetDate").isTextual() ? LocalDate.parse(schedule.get("targetDate").textValue())
                    : null;
        } catch (DateTimeException ex) {
            // As if there were none. We wrote it ourselves, so this cannot happen.
        }
        return new AskedSchedule(minutes.isInt() ? minutes.intValue() : null, date);
    }

    /** What the user wrote must never reach a log. */
    @Override
    public String toString() {
        return "AskedSchedule[***]";
    }
}
