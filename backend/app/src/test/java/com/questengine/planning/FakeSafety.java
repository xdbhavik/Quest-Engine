package com.questengine.planning;

import com.questengine.blueprint.PlanBlueprint;

/**
 * Approves everything unless the test says otherwise, without a word from a policy or a model. For tests of what surrounds
 * the review; those of the review itself use {@link PolicyReview}.
 */
class FakeSafety implements SafetyReview, SafetyReview.Case {

    volatile boolean inForce;
    /** Null to break down. */
    volatile Verdict onRequest;
    /** Null to approve. */
    volatile Verdict onPlan;

    FakeSafety() {
        reset();
    }

    void reset() {
        inForce = true;
        onRequest = new Allowed(null);
        onPlan = null;
    }

    @Override
    public boolean inForce() {
        return inForce;
    }

    @Override
    public String version() {
        return "safety-test";
    }

    @Override
    public Case open(PlanRequest request, ModelCalls.Asker model, HealthNote note) {
        return this;
    }

    @Override
    public Verdict request() {
        if (onRequest == null) {
            throw new IllegalStateException("The review broke down");
        }
        return onRequest;
    }

    @Override
    public Verdict plan(PlanBlueprint plan) {
        return onPlan == null ? new Allowed(new SafetyApproval(plan, version())) : onPlan;
    }
}
