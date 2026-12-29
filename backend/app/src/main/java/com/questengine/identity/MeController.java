package com.questengine.identity;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user's own account. It takes no user ID, so nobody can ask for someone else's. */
@RestController
@RequestMapping("/api/me")
class MeController {

    private final AccountService accounts;
    private final PolicyAcceptances policy;
    private final CurrentUser currentUser;

    MeController(AccountService accounts, PolicyAcceptances policy, CurrentUser currentUser) {
        this.accounts = accounts;
        this.policy = policy;
        this.currentUser = currentUser;
    }

    @GetMapping
    MeResponse get() {
        return respond(accounts.get(currentUser.id()));
    }

    @PatchMapping
    MeResponse update(@Valid @RequestBody UpdateMeRequest body) {
        return respond(accounts.update(currentUser.id(), body));
    }

    /** Accepting the version already accepted changes nothing. */
    @PostMapping("/policy-acceptances")
    MeResponse acceptPolicy(@Valid @RequestBody AcceptPolicyRequest body) {
        return respond(accounts.acceptPolicy(currentUser.id(), body.version()));
    }

    private MeResponse respond(User user) {
        return MeResponse.of(user, policy.status(user.id()));
    }
}
