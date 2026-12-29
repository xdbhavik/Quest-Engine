package com.questengine.planning;

import com.questengine.identity.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** What the signed-in user has left to generate this month. */
@RestController
class AllowanceController {

    private final Allowances allowances;
    private final AiModels models;
    private final CurrentUser currentUser;

    AllowanceController(Allowances allowances, AiModels models, CurrentUser currentUser) {
        this.allowances = allowances;
        this.models = models;
        this.currentUser = currentUser;
    }

    @GetMapping("/api/me/allowance")
    AllowanceResponse get() {
        String model = models.current();
        return AllowanceResponse.of(allowances.balance(currentUser.id(), model), models.plansPerMonth(model));
    }
}
