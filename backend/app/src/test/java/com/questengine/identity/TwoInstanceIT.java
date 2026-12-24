package com.questengine.identity;

import static com.questengine.ApiClient.SESSION;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import com.questengine.QuestEngineApplication;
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

    private static ConfigurableApplicationContext start() {
        return SpringApplication.run(QuestEngineApplication.class,
                "--server.port=0",
                "--management.server.port=0",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword());
    }

    private static int port(ConfigurableApplicationContext context) {
        return context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
    }
}
