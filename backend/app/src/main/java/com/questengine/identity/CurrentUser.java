package com.questengine.identity;

import java.util.UUID;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** The signed-in user of the current request. Other modules use this rather than reading the security context. */
@Component
public class CurrentUser {

    /** Refuses with 401 if nobody is signed in. */
    public UUID id() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof String id)
                || "anonymousUser".equals(id)) {
            throw new AuthenticationCredentialsNotFoundException("No signed-in user");
        }
        return UUID.fromString(id);
    }
}
