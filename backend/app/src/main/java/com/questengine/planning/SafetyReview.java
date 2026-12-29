package com.questengine.planning;

import com.questengine.blueprint.PlanBlueprint;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The safety policy of package 2.5. Until that exists there is no such bean, and without one no plan is generated. It
 * must refuse when in doubt. An exception costs an attempt and lets nothing through.
 */
interface SafetyReview {

    /** The version of the policy, which is part of what shared plans are found by. */
    String version();

    /** Before the model is asked anything. The approval of an allowed request is not looked at. */
    Verdict request(PlanRequest request);

    /** After every other check, for exactly the plan that would be saved. */
    Verdict plan(PlanRequest request, PlanBlueprint plan);

    sealed interface Verdict {
    }

    /** @param approval what lets the plan be shared as well. Null if only this user may have it */
    record Allowed(SafetyApproval approval) implements Verdict {
    }

    /** @param reasons fixed names such as {@code SELF_HARM}, which are stored and told to the model */
    record Refused(List<String> reasons) implements Verdict {

        private static final Pattern NAME = Pattern.compile("[A-Z][A-Z_]{0,63}");

        public Refused {
            reasons = List.copyOf(reasons);
            if (reasons.isEmpty() || !reasons.stream().allMatch(reason -> NAME.matcher(reason).matches())) {
                throw new IllegalArgumentException("A refusal needs reasons that are fixed names");
            }
        }
    }
}
