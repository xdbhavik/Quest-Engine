package com.questengine.identity;

import jakarta.servlet.DispatcherType;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Who may call what. Everything under /api needs a session unless it is listed here as public. Paths outside /api hold
 * nothing private on the public port, and the management port is not reachable from the internet.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, CsrfTokenRepository csrfTokens,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors, ServerProperties server,
            Clock clock) throws Exception {
        // One setting for both: how long the browser keeps the cookie is how long the session may last.
        Duration lifetime = server.getServlet().getSession().getCookie().getMaxAge();
        if (lifetime == null || !lifetime.isPositive()) {
            throw new IllegalStateException(
                    "server.servlet.session.cookie.max-age must be set and positive, but is " + lifetime);
        }
        // Loading the token on every request means the first GET sets the cookie, even one that is refused.
        CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();
        csrfHandler.setCsrfRequestAttributeName(null);

        http.authorizeHttpRequests(requests -> requests
                        // The end of an event stream is dispatched again. The request was checked when it arrived.
                        .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.ASYNC).permitAll()
                        .requestMatchers("/api/health", "/api/auth/register", "/api/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/policy").permitAll()
                        .requestMatchers("/api/admin/**").hasRole(Role.ADMIN.name())
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                // Before anything reads the session, including the CSRF check.
                .addFilterAfter(new SessionLifetimeFilter(lifetime, clock), SecurityContextHolderFilter.class)
                .addFilterBefore(new AccountMatchFilter(errors), AuthorizationFilter.class)
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokens).csrfTokenRequestHandler(csrfHandler))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint((request, response, ex) ->
                                errors.resolveException(request, response, null, ex))
                        .accessDeniedHandler((request, response, ex) ->
                                errors.resolveException(request, response, null, ex)))
                // Nothing to return to after signing in, and saving requests would create rows for anonymous callers.
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .logout(AbstractHttpConfigurer::disable);
        return http.build();
    }

    /** bcrypt, with the algorithm named in each hash so that it can be changed later. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /** The frontend reads the XSRF-TOKEN cookie and sends it back in the X-XSRF-TOKEN header. */
    @Bean
    CsrfTokenRepository csrfTokens(ServerProperties server) {
        // The same switch as the session cookie, so a proxy that ends TLS cannot drop the flag.
        boolean secure = !Boolean.FALSE.equals(server.getServlet().getSession().getCookie().getSecure());
        CookieCsrfTokenRepository tokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
        tokens.setCookieCustomizer(cookie -> cookie.secure(secure).sameSite("Lax"));
        return tokens;
    }
}
