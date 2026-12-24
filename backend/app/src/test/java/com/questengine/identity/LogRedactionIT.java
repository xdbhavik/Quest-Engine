package com.questengine.identity;

import static com.questengine.ApiClient.CSRF_COOKIE;
import static com.questengine.ApiClient.SESSION;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/** Nothing secret or personal reaches the logs, on the paths that succeed or the ones that fail. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"management.server.port=0",
        "quest-engine.rate-limits.auth.per-ip.requests=10000",
        "quest-engine.rate-limits.auth.per-user.requests=10000",
        "quest-engine.rate-limits.auth-per-email.requests=10000"})
@Import(PostgresContainer.class)
@ExtendWith(OutputCaptureExtension.class)
class LogRedactionIT {

    private static final String EMAIL = "private.person@example.com";
    private static final String PASSWORD = "very-secret-passphrase";
    private static final String WRONG_PASSWORD = "mistyped-secret-passphrase";

    @LocalServerPort
    private int port;

    @Test
    void logsHoldNoPasswordsEmailsTokensOrSessionIds(CapturedOutput output) throws Exception {
        List<String> secrets = new ArrayList<>(List.of(EMAIL, PASSWORD, WRONG_PASSWORD, "$2a$", "{bcrypt}"));
        ApiClient client = new ApiClient(port);
        Map<String, String> account = Map.of("email", EMAIL, "username", "someone", "password", PASSWORD);
        Map<String, String> login = Map.of("email", EMAIL, "password", PASSWORD);

        assertStatus(201, client.post("/api/auth/register", account).statusCode());
        // Duplicates reach the database, whose error could repeat the row.
        assertStatus(409, client.post("/api/auth/register", account).statusCode());
        assertStatus(409, client.post("/api/auth/register",
                Map.of("email", "second@example.com", "username", "someone", "password", PASSWORD)).statusCode());
        assertStatus(400, client.post("/api/auth/register", "{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD)
                .statusCode());
        assertStatus(400, client.post("/api/auth/register",
                Map.of("email", EMAIL, "username", "x", "password", PASSWORD)).statusCode());
        assertStatus(401, client.post("/api/auth/login", Map.of("email", EMAIL, "password", WRONG_PASSWORD))
                .statusCode());
        assertStatus(200, client.post("/api/auth/login", login).statusCode());
        secrets.addAll(sessionIds(client.cookie(SESSION)));
        secrets.add(client.cookie(CSRF_COOKIE));
        assertStatus(200, client.get("/api/me").statusCode());
        assertStatus(200, client.patch("/api/me", Map.of("dailyBudgetMinutes", 45)).statusCode());
        assertStatus(403, client.send("PATCH", "/api/me", "{}", Map.of()).statusCode());
        assertStatus(204, client.post("/api/auth/logout", null).statusCode());
        secrets.add(client.cookie(CSRF_COOKIE));

        // The capture works, so finding nothing below means something.
        assertThat(output.getAll()).contains("Request completed", "users_email_key");
        assertThat(secrets).hasSize(9).doesNotContainNull();
        assertThat(output.getAll()).doesNotContain(secrets.toArray(String[]::new));
        assertThat(output.getAll()).doesNotContain("second@example.com");
    }

    private static List<String> sessionIds(String cookie) {
        return List.of(cookie, new String(Base64.getDecoder().decode(cookie), StandardCharsets.UTF_8));
    }

    private static void assertStatus(int expected, int actual) {
        assertThat(actual).isEqualTo(expected);
    }
}
