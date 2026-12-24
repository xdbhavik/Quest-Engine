package com.questengine.identity;

import static com.questengine.ApiClient.CSRF_COOKIE;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/** The override docker-compose.yml uses for local development over plain HTTP. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "server.servlet.session.cookie.secure=false"})
@Import(PostgresContainer.class)
class SecureCookieIT {

    @LocalServerPort
    private int port;

    @Test
    void theOverrideTurnsSecureOffAndNothingElse() throws Exception {
        assertThat(ApiClient.setCookieHeader(new ApiClient(port).get("/api/me"), CSRF_COOKIE))
                .contains("SameSite=Lax")
                .doesNotContain("Secure");
    }
}
