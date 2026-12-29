package com.questengine.planning;

import com.questengine.blueprint.PlanBlueprint;
import com.questengine.planning.ModelCalls.CallFailedException;
import com.questengine.planning.SafetyPolicy.Health;
import com.questengine.planning.SafetyPolicy.Measure;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides whether a request may be planned and whether a plan may be saved (package 2.5). While no approved policy is in
 * force no plan is generated. It must refuse when in doubt. An exception costs an attempt and lets nothing through.
 */
interface SafetyReview {

    /** Whether there is an approved policy to review by. */
    boolean inForce();

    /** The version of the policy and of our checks, which is part of what shared plans are found by. */
    String version();

    /**
     * Opens the review of one attempt at a request.
     *
     * @param model what its model calls are made and paid for with
     * @param note  what earlier attempts found, and where to write down at once what this one finds
     */
    Case open(PlanRequest request, ModelCalls.Asker model, HealthNote note);

    /** That a job is about health. Once made it stands for all its attempts, whatever a model says later. */
    interface HealthNote {

        boolean isMade();

        void make();
    }

    /** One request and the plan that was made for it, in this order. */
    interface Case {

        /** Before the model is asked for a draft. The approval of an allowed request is not looked at. */
        Verdict request() throws CallFailedException, InterruptedException;

        /** After every other check, for exactly the plan that would be saved. */
        Verdict plan(PlanBlueprint plan) throws CallFailedException, InterruptedException;
    }

    sealed interface Verdict {
    }

    /**
     * @param approval what lets the plan be shared as well. Null if only this user may have it
     * @param health   what applies to it if it is about health, or else null. Such a plan is never shared
     */
    record Allowed(SafetyApproval approval, Health health) implements Verdict {

        public Allowed {
            if (approval != null && health != null) {
                throw new IllegalArgumentException("A plan about health is never shared");
            }
        }

        Allowed(SafetyApproval approval) {
            this(approval, null);
        }
    }

    /**
     * @param reasons  fixed names such as {@code SELF_HARM}, which are stored and told to the model
     * @param exceeded the measures whose limits were passed, which are too
     */
    record Refused(List<String> reasons, List<Measure> exceeded) implements Verdict {

        private static final Pattern NAME = Pattern.compile("[A-Z][A-Z_]{0,63}");
        private static final Set<String> REPAIRABLE =
                Set.of(SafetyPolicy.TARGET_OUT_OF_BOUNDS, SafetyPolicy.TARGET_WITHOUT_LIMIT);

        public Refused {
            reasons = List.copyOf(reasons);
            exceeded = List.copyOf(exceeded);
            if (reasons.isEmpty() || !reasons.stream().allMatch(reason -> NAME.matcher(reason).matches())) {
                throw new IllegalArgumentException("A refusal needs reasons that are fixed names");
            }
        }

        Refused(List<String> reasons) {
            this(reasons, List.of());
        }

        /** Whether another draft may do better. Only for targets: anything else that is refused ends the job. */
        boolean isRepairable() {
            return REPAIRABLE.containsAll(reasons);
        }
    }
}
