package com.questengine.identity;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user's own account. It takes no user ID, so nobody can ask for someone else's. */
@RestController
@RequestMapping("/api/me")
class MeController {

    private final AccountService accounts;
    private final CurrentUser currentUser;

    MeController(AccountService accounts, CurrentUser currentUser) {
        this.accounts = accounts;
        this.currentUser = currentUser;
    }

    @GetMapping
    MeResponse get() {
        return MeResponse.of(accounts.get(currentUser.id()));
    }

    @PatchMapping
    MeResponse update(@Valid @RequestBody UpdateMeRequest body) {
        return MeResponse.of(accounts.update(currentUser.id(), body));
    }
}
