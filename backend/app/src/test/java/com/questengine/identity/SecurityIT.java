package com.questengine.identity;

import static com.questengine.ApiClient.CSRF_COOKIE;
import static com.questengine.ApiClient.CSRF_HEADER;
import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** The security rules over HTTP, with no test-only openings. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@AutoConfigureObservability(tracing = false)
@Import(PostgresContainer.class)
class SecurityIT {

    @LocalServerPort
    private int port;
    @LocalManagementPort
    private int managementPort;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    @ParameterizedTest
    @ValueSource(strings = {"/api/me", "/api", "/api/nope", "/api/health/more", "/api/auth/logout"})
    void everythingUnderApiNeedsALogin(String path) throws Exception {
        assertError(new ApiClient(port).get(path), 401, "UNAUTHORIZED");
    }

    @Test
    void aForgedSessionCookieIsNoLogin() throws Exception {
        ApiClient client = new ApiClient(port).setCookie(ApiClient.SESSION, "bm90LWEtc2Vzc2lvbg==");
        assertError(client.get("/api/me"), 401, "UNAUTHORIZED");
    }

    @Test
    void healthAndManagementNeedNoLogin() throws Exception {
        assertThat(new ApiClient(port).get("/api/health").statusCode()).isEqualTo(200);
        ApiClient management = new ApiClient(managementPort);
        assertThat(management.get("/actuator/health/readiness").statusCode()).isEqualTo(200);
        assertThat(management.get("/actuator/prometheus").statusCode()).isEqualTo(200);
    }

    @Test
    void theFirstGetSetsTheCsrfCookieEvenWhenRefused() throws Exception {
        HttpResponse<String> response = new ApiClient(port).get("/api/me");

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(ApiClient.setCookieHeader(response, CSRF_COOKIE))
                .contains("; Secure", "SameSite=Lax", "Path=/")
                .doesNotContain("HttpOnly");
    }

    @ParameterizedTest
    @CsvSource({
            "POST, /api/auth/register",
            "POST, /api/auth/login",
            "POST, /api/auth/logout",
            "PATCH, /api/me",
    })
    void aStateChangeNeedsTheRightCsrfToken(String method, String path) throws Exception {
        ApiClient client = new ApiClient(port);
        assertError(client.send(method, path, "{}", Map.of()), 403, "FORBIDDEN");

        client.get("/api/health");
        assertThat(client.cookie(CSRF_COOKIE)).isNotBlank();
        assertError(client.send(method, path, "{}", Map.of()), 403, "FORBIDDEN");
        assertError(client.send(method, path, "{}", Map.of(CSRF_HEADER, "wrong-token")), 403, "FORBIDDEN");
    }

    @Test
    void theRightCsrfTokenIsAccepted() throws Exception {
        // Past the CSRF check, an anonymous caller is refused for having no login instead.
        assertError(new ApiClient(port).patch("/api/me", "{}"), 401, "UNAUTHORIZED");
    }

    @Test
    void anonymousRequestsCreateNoSession() throws Exception {
        ApiClient client = new ApiClient(port);
        client.get("/api/me");
        client.get("/api/health");
        client.patch("/api/me", "{}");

        assertThat(client.cookie(ApiClient.SESSION)).isNull();
        assertThat(jdbc.sql("SELECT count(*) FROM spring_session").query(Integer.class).single()).isZero();
    }

    /** The rules above only protect /api, so no route may live anywhere else. */
    @Test
    void everyRouteIsUnderApi() {
        assertThat(mappings.getHandlerMethods().keySet())
                .flatExtracting(info -> info.getPatternValues())
                .isNotEmpty()
                .allSatisfy(pattern -> assertThat((String) pattern).matches("/api/.*|/error"));
    }
}
