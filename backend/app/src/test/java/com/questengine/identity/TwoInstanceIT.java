package com.questengine.identity;

import static com.questengine.ApiClient.SESSION;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import com.questengine.QuestEngineApplication;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** What a rolling deploy needs: sessions live in the database, not in an instance. */
@Testcontainers
class TwoInstanceIT {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(PostgresContainer.IMAGE);

    private static final Map<String, String> ACCOUNT =
            Map.of("email", "ann@example.com", "username", "ann", "password", "correct horse battery");
    private static final Map<String, String> LOGIN =
            Map.of("email", "ann@example.com", "password", "correct horse battery");

    @Test
    void aSessionSurvivesARestartAndLogoutReachesEveryInstance() throws Exception {
        ApiClient browser;
        String session;
        try (ConfigurableApplicationContext first = start()) {
            browser = new ApiClient(port(first));
            assertThat(browser.post("/api/auth/register", ACCOUNT).statusCode()).isEqualTo(201);
            assertThat(browser.post("/api/auth/login", LOGIN).statusCode()).isEqualTo(200);
            session = browser.cookie(SESSION);
        }
        try (ConfigurableApplicationContext restarted = start(); ConfigurableApplicationContext other = start()) {
            // Signed in on an instance that has since stopped, and still signed in on both new ones.
            ApiClient onRestarted = new ApiClient(port(restarted)).setCookie(SESSION, session);
            ApiClient onOther = new ApiClient(port(other)).setCookie(SESSION, session);
            assertThat(onOther.get("/api/nope").statusCode()).isEqualTo(404);

            assertThat(onRestarted.post("/api/auth/logout", null).statusCode()).isEqualTo(204);

            ApiClient.assertError(onOther.get("/api/nope"), 401, "UNAUTHORIZED");
        }
    }

    @Test
    void instancesShareOneRateLimit() throws Exception {
        String limit = "--quest-engine.rate-limits.auth.per-ip.requests=4";
        try (ConfigurableApplicationContext first = start(limit); ConfigurableApplicationContext other = start(limit)) {
            Map<String, String> login = Map.of("email", "nobody@example.com", "password", "correct horse battery");
            // A separate client address, so the other test's requests are not counted here.
            Map<String, String> from = Map.of("X-Forwarded-For", "203.0.113.77");
            for (ConfigurableApplicationContext instance : List.of(first, other, first, other)) {
                assertThat(new ApiClient(port(instance)).post("/api/auth/login", login, from).statusCode())
                        .isEqualTo(401);
            }
            ApiClient.assertError(new ApiClient(port(first)).post("/api/auth/login", login, from), 429,
                    "TOO_MANY_REQUESTS");
            ApiClient.assertError(new ApiClient(port(other)).post("/api/auth/login", login, from), 429,
                    "TOO_MANY_REQUESTS");
        }
    }

    private static ConfigurableApplicationContext start(String... extra) {
        List<String> arguments = new ArrayList<>(List.of(
                "--server.port=0",
                "--management.server.port=0",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword()));
        arguments.addAll(List.of(extra));
        return SpringApplication.run(QuestEngineApplication.class, arguments.toArray(String[]::new));
    }

    private static int port(ConfigurableApplicationContext context) {
        return context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
    }
}
