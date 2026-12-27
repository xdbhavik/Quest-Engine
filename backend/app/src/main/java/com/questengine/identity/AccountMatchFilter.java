package com.questengine.identity;

import com.questengine.shared.error.ApiException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Refuses a call made for one account while the session belongs to another, which happens when someone else signs in in
 * the same browser. The web app names the account it is showing, so it is never answered with another's data and never
 * changes it. The session is read once for the request, so what is checked is what answers. A call that names no account,
 * or has no session, is left to the usual rules.
 */
class AccountMatchFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Account-Id";

    private final HandlerExceptionResolver errors;

    AccountMatchFilter(HandlerExceptionResolver errors) {
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String asked = request.getHeader(HEADER);
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (asked != null && authentication != null && authentication.getPrincipal() instanceof String id
                && !"anonymousUser".equals(id) && !id.equals(asked)) {
            errors.resolveException(request, response, null, new ApiException(HttpStatus.CONFLICT,
                    "ACCOUNT_CHANGED", "Another account is signed in on this browser.", Map.of()));
            return;
        }
        chain.doFilter(request, response);
    }
}
