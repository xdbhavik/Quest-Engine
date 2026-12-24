package com.questengine.identity;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ends a session a fixed time after sign-in, however much it is used. The session is deleted before anyone reads who is
 * signed in, so the request carries on as anonymous. A session with no sign-in time is ended too.
 */
class SessionLifetimeFilter extends OncePerRequestFilter {

    /** The session attribute that holds the {@link Instant} of sign-in. */
    static final String LOGIN_TIME = "loginTime";

    private final Duration lifetime;
    private final Clock clock;

    SessionLifetimeFilter(Duration lifetime, Clock clock) {
        this.lifetime = lifetime;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        if (session != null && !(session.getAttribute(LOGIN_TIME) instanceof Instant signedIn
                && clock.instant().isBefore(signedIn.plus(lifetime)))) {
            session.invalidate();
        }
        chain.doFilter(request, response);
    }
}
