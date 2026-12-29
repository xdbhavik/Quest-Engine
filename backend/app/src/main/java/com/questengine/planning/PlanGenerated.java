package com.questengine.planning;

import com.questengine.blueprint.PlanBlueprint;
import java.util.UUID;

/**
 * A job made a plan. Publish it from the step that saves the job's result, so that it is heard only if that is kept.
 *
 * @param request  what the plan was generated from, and nothing else may have been used
 * @param plan     as it was generated and validated, before any edit
 * @param approval null if the safety review did not approve the plan, which is then not shared
 */
record PlanGenerated(UUID jobId, ShareableRequest request, PlanVersions versions, PlanBlueprint plan,
        SafetyApproval approval) {

    @Override
    public String toString() {
        return "PlanGenerated[jobId=" + jobId + "]";
    }
}
