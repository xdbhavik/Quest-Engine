package com.questengine.identity;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Limit;
import com.questengine.shared.config.QuestEngineProperties.Policy;
import com.questengine.shared.web.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
class AuthController {

    private final AccountService accounts;
    private final LoginSessions sessions;
    private final CurrentUser currentUser;
    private final PolicyFiles policy;
    private final PolicyAcceptances acceptances;
    private final RateLimiter limiter;
    private final Policy limits;
    private final Limit perEmail;

    AuthController(AccountService accounts, LoginSessions sessions, CurrentUser currentUser, PolicyFiles policy,
            PolicyAcceptances acceptances, RateLimiter limiter, QuestEngineProperties properties) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.currentUser = currentUser;
        this.policy = policy;
        this.acceptances = acceptances;
        this.limiter = limiter;
        this.limits = properties.rateLimits().auth();
        this.perEmail = properties.rateLimits().authPerEmail();
    }

    /** What the registration form shows and asks to accept. It is the same for everyone, so it needs no session. */
    @GetMapping("/policy")
    PolicyResponse policy() {
        return new PolicyResponse(policy.current().orElse(null));
    }

    /** Does not sign in. */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    void register(@Valid @RequestBody RegisterRequest body, HttpServletRequest request) {
        limitByEmail(request, body.email());
        accounts.register(body);
    }

    @PostMapping("/login")
    MeResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request,
            HttpServletResponse response) {
        limitByEmail(request, body.email());
        User user = accounts.authenticate(body);
        sessions.start(user, request, response);
        return MeResponse.of(user, acceptances.status(user.id()));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest request, HttpServletResponse response) {
        // Its own buckets, so that used-up sign-in limits never keep anyone signed in.
        limiter.check("logout", limits, request.getRemoteAddr(), currentUser.id().toString());
        sessions.end(request, response);
    }

    /** Counted by the submitted email whether or not the account exists, so the limit gives nothing away. */
    private void limitByEmail(HttpServletRequest request, String email) {
        limiter.checkClaimed("auth", limits, perEmail, request.getRemoteAddr(), email);
    }
}
