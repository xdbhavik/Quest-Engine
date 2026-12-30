package com.questengine.planning;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.blueprint.GeneratedPlans;
import com.questengine.blueprint.PlainText;
import com.questengine.blueprint.StartingLevel;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * What a user asks a custom plan for (task 2.6.1). Text is cleaned as it is read, so the rules apply to what will be
 * stored.
 *
 * @param requestKey       chosen by the client and repeated when it sends the same request again
 * @param topic            what the plan is about, as the user confirmed it
 * @param language         the language wanted for resources, null for any
 * @param wishes           constraints in the user's own words, null or blank for none. A plan made with them is private
 * @param dailyMinutes     null for the account's daily budget. Like the date it only fills in the preview
 * @param targetDate       null for none
 * @param keySource        whose key pays. It is never replaced by the other one
 * @param model            the model to use with the user's own key. With ours it may be null, for the one in use
 * @param templateDeclined true once the user has seen the catalog's roadmap for this topic and wants another. Null is no
 * @param newPlan          true for a plan of their own even if there is a shared one. Null is no
 */
record GenerateRequest(
        @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{1,128}") String requestKey,
        @NotBlank @Size(max = GeneratedPlans.MAX_TITLE) String topic,
        @NotNull StartingLevel level,
        @NotNull PlanCost cost,
        @Pattern(regexp = GenerationInput.LANGUAGE_FORMAT) String language,
        @Size(max = MAX_WISHES) String wishes,
        @Min(1) @Max(1440) Integer dailyMinutes,
        LocalDate targetDate,
        @NotNull KeySource keySource,
        @Pattern(regexp = "[A-Za-z0-9._:/-]{1,100}") String model,
        Boolean templateDeclined,
        Boolean newPlan) {

    /** A PLACEHOLDER: neither plan limits it. */
    static final int MAX_WISHES = 500;

    GenerateRequest {
        topic = PlainText.line(topic, GeneratedPlans.MAX_TITLE);
        wishes = PlainText.block(wishes, MAX_WISHES);
        if (wishes != null && wishes.isBlank()) {
            wishes = null;
        }
        templateDeclined = Boolean.TRUE.equals(templateDeclined);
        newPlan = Boolean.TRUE.equals(newPlan);
    }

    /** All of it that a plan is made from. */
    PlanRequest plan() {
        return new PlanRequest(topic, level, language, cost, wishes);
    }

    /**
     * What is stored with the job, and what makes another request with the same key a different one. Beside the plan's
     * own fields it holds what no model is told.
     */
    ObjectNode input() {
        ObjectNode input = GenerationInput.write(plan());
        new AskedSchedule(dailyMinutes, targetDate).write(input);
        input.putObject("choices").put("templateDeclined", templateDeclined).put("newPlan", newPlan);
        return input;
    }

    /** Spring logs request bodies through this. What the user wrote must never reach a log. */
    @Override
    public String toString() {
        return "GenerateRequest[***]";
    }
}
