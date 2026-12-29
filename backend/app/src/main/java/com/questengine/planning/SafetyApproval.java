package com.questengine.planning;

import com.questengine.blueprint.PlanBlueprint;
import java.util.Objects;

/**
 * The safety review of package 2.5 approved exactly this plan. Only that review may make one; until it exists nothing
 * can be shared.
 *
 * @param safetyVersion the version of the safety policy it was reviewed under
 */
record SafetyApproval(PlanBlueprint plan, String safetyVersion) {

    SafetyApproval {
        Objects.requireNonNull(plan);
        Objects.requireNonNull(safetyVersion);
    }

    boolean covers(PlanBlueprint other, PlanVersions versions) {
        return plan.equals(other) && safetyVersion.equals(versions.safety());
    }

    /** The plan must not reach a log before it is known that it may. */
    @Override
    public String toString() {
        return "SafetyApproval[***]";
    }
}
