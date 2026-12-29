package com.questengine.planning;

import java.util.Optional;
import org.springframework.stereotype.Component;

/** What a plan that is made now is found by in the shared cache, and what a plan must have to be served from it. */
@Component
class CurrentVersions {

    private final PlanChecks checks;
    private final SafetyReview safety;

    CurrentVersions(PlanChecks checks, SafetyReview safety) {
        this.checks = checks;
        this.safety = safety;
    }

    /** Empty while no safety policy is in force. No plan may then be served, not even one that was made before. */
    Optional<PlanVersions> of(String model) {
        return safety.inForce()
                ? Optional.of(new PlanVersions(model, GeneratorPrompt.VERSION, checks.version(), safety.version()))
                : Optional.empty();
    }
}
