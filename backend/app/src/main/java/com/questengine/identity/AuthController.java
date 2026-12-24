package com.questengine.identity;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Policy;
import com.questengine.shared.web.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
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
    private final RateLimiter limiter;
    private final Policy limits;

    AuthController(AccountService accounts, LoginSessions sessions, CurrentUser currentUser, RateLimiter limiter,
            QuestEngineProperties properties) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.currentUser = currentUser;
        this.limiter = limiter;
        this.limits = properties.rateLimits().auth();
    }

    /** Does not sign in. */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    void register(@Valid @RequestBody RegisterRequest body, HttpServletRequest request) {
        limit(request, body.email());
        accounts.register(body);
    }

    @PostMapping("/login")
    MeResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request,
            HttpServletResponse response) {
        limit(request, body.email());
        User user = accounts.authenticate(body);
        sessions.start(user, request, response);
        return MeResponse.of(user);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest request, HttpServletResponse response) {
        limit(request, currentUser.id().toString());
        sessions.end(request, response);
    }

    /** Counted by the submitted email whether or not the account exists, so the limit gives nothing away. */
    private void limit(HttpServletRequest request, String userKey) {
        limiter.check("auth", limits, request.getRemoteAddr(), userKey);
    }
}
