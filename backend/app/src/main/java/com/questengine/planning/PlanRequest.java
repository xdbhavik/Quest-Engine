package com.questengine.planning;

import com.questengine.blueprint.StartingLevel;

/**
 * What a user asks a custom plan for. Only what changes the plan's content is here; minutes a day and the target date
 * are applied at enrollment.
 *
 * @param topic        what the plan is about, as the user confirmed it, never the raw goal text
 * @param language     the language wanted for resources, such as {@code en} or {@code en-GB}, null for any
 * @param freeText     constraints in the user's own words, null or blank for none
 */
public record PlanRequest(String topic, StartingLevel level, String language, PlanCost cost, String freeText) {

    /** What the user wrote must never reach a log. */
    @Override
    public String toString() {
        return "PlanRequest[***]";
    }
}
