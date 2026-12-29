package com.questengine.blueprint;

import com.questengine.shared.config.QuestEngineProperties;
import jakarta.validation.Validation;

/** The rules as the application has them, for tests of other packages that start no application. */
public final class RealPlanRules {

    private RealPlanRules() {
    }

    public static PlanRules with(QuestEngineProperties properties) {
        return new PlanRules(Validation.buildDefaultValidatorFactory().getValidator(), new DraftGraph(properties));
    }
}
