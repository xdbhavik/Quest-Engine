package com.questengine.planning;

import com.questengine.blueprint.PlanBlueprint;

/** Approves everything unless the test says otherwise. The real review comes with package 2.5. */
class FakeSafety implements SafetyReview {

    /** Null to break down. */
    volatile Verdict onRequest;
    /** Null to approve. */
    volatile Verdict onPlan;

    FakeSafety() {
        reset();
    }

    void reset() {
        onRequest = new Allowed(null);
        onPlan = null;
    }

    @Override
    public String version() {
        return "safety-test";
    }

    @Override
    public Verdict request(PlanRequest request) {
        if (onRequest == null) {
            throw new IllegalStateException("The review broke down");
        }
        return onRequest;
    }

    @Override
    public Verdict plan(PlanRequest request, PlanBlueprint plan) {
        return onPlan == null ? new Allowed(new SafetyApproval(plan, version())) : onPlan;
    }
}
