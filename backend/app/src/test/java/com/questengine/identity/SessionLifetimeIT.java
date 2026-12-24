package com.questengine.identity;

import static com.questengine.ApiClient.SESSION;
import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * A session ends 30 days after sign-in. Only the application's clock is moved. The idle timeout is Spring Session's, on
 * the real clock, so it plays no part here.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@Import(PostgresContainer.class)
class SessionLifetimeIT {

    private static final Map<String, String> LOGIN =
            Map.of("email", "ann@example.com", "password", "correct horse battery");

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcClient jdbc;
    @MockitoBean
    private Clock clock;

    private final Instant signedIn = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private ApiClient client;

    @BeforeEach
    void signIn() throws Exception {
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("DELETE FROM spring_session").update();
        at(Duration.ZERO);
        client = new ApiClient(port);
        assertThat(client.post("/api/auth/register", Map.of("email", "ann@example.com", "username", "ann",
                "password", "correct horse battery")).statusCode()).isEqualTo(201);
        assertThat(client.post("/api/auth/login", LOGIN).statusCode()).isEqualTo(200);
    }

    @Test
    void worksForThirtyDaysAndUseDoesNotExtendThem() throws Exception {
        for (int day : new int[] {1, 10, 20, 29}) {
            at(Duration.ofDays(day));
            assertThat(client.get("/api/me").statusCode()).as("day " + day).isEqualTo(200);
        }
        at(Duration.ofDays(30).minusSeconds(1));
        assertThat(client.get("/api/me").statusCode()).isEqualTo(200);

        at(Duration.ofDays(30).plusSeconds(1));
        assertError(client.get("/api/me"), 401, "UNAUTHORIZED");

        assertThat(sessionCount()).isZero();
    }

    @Test
    void anOldSessionIsRefusedForAChangeToo() throws Exception {
        at(Duration.ofDays(31));

        assertError(client.patch("/api/me", Map.of("dailyBudgetMinutes", 5)), 401, "UNAUTHORIZED");

        assertThat(sessionCount()).isZero();
        assertThat(jdbc.sql("SELECT daily_budget_minutes FROM users").query(Integer.class).single()).isEqualTo(60);
    }

    @Test
    void logoutWithAnExpiredSessionIsRefusedAndDeletesIt() throws Exception {
        at(Duration.ofDays(31));

        assertError(client.post("/api/auth/logout", null), 401, "UNAUTHORIZED");

        assertThat(sessionCount()).isZero();
    }

    @Test
    void aSessionWithNoSignInTimeIsRefused() throws Exception {
        assertThat(jdbc.sql("DELETE FROM spring_session_attributes WHERE attribute_name = 'loginTime'").update())
                .isEqualTo(1);

        assertError(client.get("/api/me"), 401, "UNAUTHORIZED");

        assertThat(sessionCount()).isZero();
    }

    @Test
    void signingInAgainStartsANewThirtyDays() throws Exception {
        String old = client.cookie(SESSION);
        at(Duration.ofDays(31));

        HttpResponse<String> response = client.post("/api/auth/login", LOGIN);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(client.cookie(SESSION)).isNotEqualTo(old);
        at(Duration.ofDays(60));
        assertThat(client.get("/api/me").statusCode()).isEqualTo(200);
        assertThat(sessionCount()).isEqualTo(1);
    }

    private void at(Duration sinceSignIn) {
        when(clock.instant()).thenReturn(signedIn.plus(sinceSignIn));
    }

    private int sessionCount() {
        return jdbc.sql("SELECT count(*) FROM spring_session").query(Integer.class).single();
    }
}
