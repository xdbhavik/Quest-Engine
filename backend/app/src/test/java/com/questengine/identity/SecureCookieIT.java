package com.questengine.identity;

import static com.questengine.ApiClient.CSRF_COOKIE;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.net.http.HttpResponse;
import java.util.Map;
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
        ApiClient client = new ApiClient(port);
        assertThat(ApiClient.setCookieHeader(client.get("/api/me"), CSRF_COOKIE))
                .contains("SameSite=Lax")
                .doesNotContain("Secure");

        String password = "correct horse battery";
        assertThat(client.post("/api/auth/register",
                Map.of("email", "ann@example.com", "username", "ann", "password", password)).statusCode())
                .isEqualTo(201);
        HttpResponse<String> login = client.post("/api/auth/login",
                Map.of("email", "ann@example.com", "password", password));

        assertThat(login.statusCode()).as(login.body()).isEqualTo(200);
        assertThat(ApiClient.setCookieHeader(login, ApiClient.SESSION))
                .contains("HttpOnly", "SameSite=Lax")
                .doesNotContain("Secure");
    }
}
