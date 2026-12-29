package com.questengine.identity;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** GET and PATCH /me over HTTP against real PostgreSQL. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@Import(PostgresContainer.class)
class MeIT {

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private DataSource dataSource;

    private ApiClient client;

    @BeforeEach
    void signIn() throws Exception {
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("DELETE FROM spring_session").update();
        client = new ApiClient(port);
        Map<String, String> account =
                Map.of("email", "ann@example.com", "username", "ann", "password", "correct horse battery");
        assertThat(client.post("/api/auth/register", account).statusCode()).isEqualTo(201);
        assertThat(client.post("/api/auth/login",
                Map.of("email", "ann@example.com", "password", "correct horse battery")).statusCode()).isEqualTo(200);
    }

    @Test
    void aCallMadeForAnotherAccountIsRefusedAndChangesNothing() throws Exception {
        String other = "00000000-0000-0000-0000-000000000002";
        String ann = ApiClient.body(client.get("/api/me")).get("id").asText();
        Map<String, String> stale = new LinkedHashMap<>(client.csrfHeaders());
        stale.put("X-Account-Id", other);

        assertError(client.send("GET", "/api/me", null, Map.of("X-Account-Id", other)), 409, "ACCOUNT_CHANGED");
        assertError(client.send("GET", "/api/roadmaps", null, Map.of("X-Account-Id", other)), 409,
                "ACCOUNT_CHANGED");
        assertError(client.send("PATCH", "/api/me", Map.of("dailyBudgetMinutes", 30), stale), 409,
                "ACCOUNT_CHANGED");

        assertThat(jdbc.sql("SELECT daily_budget_minutes FROM users").query(Integer.class).single()).isEqualTo(60);
        assertThat(client.send("GET", "/api/me", null, Map.of("X-Account-Id", ann)).statusCode()).isEqualTo(200);
        // With nobody signed in the answer stays "sign in".
        assertError(new ApiClient(port).send("GET", "/api/me", null, Map.of("X-Account-Id", other)), 401,
                "UNAUTHORIZED");
    }

    @Test
    void withoutAPolicySharingCanBeTurnedOffButNotOn() throws Exception {
        assertError(client.put("/api/me/cache-sharing", Map.of("enabled", true)), 409, "POLICY_NOT_ACCEPTED");
        // On since a time when there was one.
        jdbc.sql("UPDATE users SET cache_sharing_since = now()").update();
        assertThat(ApiClient.body(client.get("/api/me")).get("cacheSharing").asBoolean()).isTrue();

        assertThat(client.put("/api/me/cache-sharing", Map.of("enabled", false)).statusCode()).isEqualTo(204);

        assertThat(ApiClient.body(client.get("/api/me")).get("cacheSharing").asBoolean()).isFalse();
    }

    @Test
    void showsTheProfileAndStreak() throws Exception {
        jdbc.sql("UPDATE users SET current_streak = 3, longest_streak = 9, streak_freezes = 2, "
                + "last_active_date = DATE '2026-12-20', total_xp = 500").update();

        HttpResponse<String> response = client.get("/api/me");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode me = ApiClient.body(response);
        assertThat(me.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "username", "email", "role",
                "timezone", "dailyBudgetMinutes", "streak", "xp", "cacheSharing");
        assertThat(me.get("username").asText()).isEqualTo("ann");
        assertThat(me.get("timezone").asText()).isEqualTo("UTC");
        assertThat(me.get("dailyBudgetMinutes").asInt()).isEqualTo(60);
        assertThat(me.at("/streak/current").asInt()).isEqualTo(3);
        assertThat(me.at("/streak/longest").asInt()).isEqualTo(9);
        assertThat(me.at("/streak/lastActiveDate").asText()).isEqualTo("2026-12-20");
        assertThat(me.at("/streak/freezes").asInt()).isEqualTo(2);
        assertThat(me.at("/xp/total").asLong()).isEqualTo(500);
        assertThat(me.at("/xp/level").asInt()).isEqualTo(3);
        assertThat(response.body()).doesNotContain("bcrypt", "password");
    }

    @Test
    void aNewAccountIsAtLevelOneAndAChangeReportsTheSameXp() throws Exception {
        JsonNode me = ApiClient.body(client.get("/api/me"));
        assertThat(me.at("/xp/total").asLong()).isZero();
        assertThat(me.at("/xp/level").asInt()).isEqualTo(1);

        jdbc.sql("UPDATE users SET total_xp = 400").update();

        JsonNode changed = ApiClient.body(client.patch("/api/me", Map.of("dailyBudgetMinutes", 30)));
        assertThat(changed.at("/xp/total").asLong()).isEqualTo(400);
        assertThat(changed.at("/xp/level").asInt()).isEqualTo(3);
    }

    @Test
    void needsALogin() throws Exception {
        assertError(new ApiClient(port).get("/api/me"), 401, "UNAUTHORIZED");
        assertError(new ApiClient(port).patch("/api/me", Map.of("timezone", "Europe/London")), 401, "UNAUTHORIZED");
    }

    @Test
    void eachSettingChangesAlone() throws Exception {
        JsonNode me = ApiClient.body(client.patch("/api/me", Map.of("timezone", "Asia/Kolkata")));
        assertThat(me.get("timezone").asText()).isEqualTo("Asia/Kolkata");
        assertThat(me.get("dailyBudgetMinutes").asInt()).isEqualTo(60);

        for (int budget : new int[] {1, 1440}) {
            me = ApiClient.body(client.patch("/api/me", Map.of("dailyBudgetMinutes", budget)));
            assertThat(me.get("dailyBudgetMinutes").asInt()).isEqualTo(budget);
            assertThat(me.get("timezone").asText()).isEqualTo("Asia/Kolkata");
        }
        assertThat(ApiClient.body(client.get("/api/me"))).isEqualTo(me);
    }

    @Test
    void anEmptyChangeChangesNothing() throws Exception {
        Map<String, Object> before = row();

        HttpResponse<String> response = client.patch("/api/me", "{}");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(row()).isEqualTo(before);
    }

    @Test
    void anExplicitNullMeansNoChange() throws Exception {
        Map<String, Object> before = row();

        HttpResponse<String> response = client.patch("/api/me", "{\"timezone\":null,\"dailyBudgetMinutes\":null}");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(row()).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"timezone\":\"+05:30\"}",
            "{\"timezone\":\"asia/kolkata\"}",
            "{\"timezone\":\"Mars/Olympus\"}",
            "{\"timezone\":\"\"}",
            "{\"dailyBudgetMinutes\":0}",
            "{\"dailyBudgetMinutes\":1441}",
            "{\"dailyBudgetMinutes\":-5}",
            "{\"timezone\":\"Europe/London\",\"dailyBudgetMinutes\":0}",
    })
    void invalidSettingsAreRefused(String body) throws Exception {
        Map<String, Object> before = row();

        assertError(client.patch("/api/me", body), 400, "VALIDATION_FAILED");

        assertThat(row()).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"role\":\"ADMIN\"}",
            "{\"totalXp\":999}",
            "{\"total_xp\":999}",
            "{\"streak\":{\"current\":99}}",
            "{\"currentStreak\":99}",
            "{\"longestStreak\":99}",
            "{\"lastActiveDate\":\"2026-01-01\"}",
            "{\"streakFreezes\":2}",
            "{\"email\":\"other@example.com\"}",
            "{\"username\":\"other\"}",
            "{\"id\":\"00000000-0000-0000-0000-000000000000\"}",
            "{\"timezone\":\"Europe/London\",\"role\":\"ADMIN\"}",
            "{\"dailyBudgetMinutes\":1.5}",
            "{\"dailyBudgetMinutes\":\"many\"}",
            "{\"dailyBudgetMinutes\":\"30\"}",
            "{\"dailyBudgetMinutes\":\"\"}",
            "{\"dailyBudgetMinutes\":\"  \"}",
    })
    void otherFieldsCannotBeChanged(String body) throws Exception {
        Map<String, Object> before = row();

        assertError(client.patch("/api/me", body), 400, "MALFORMED_JSON");

        assertThat(row()).isEqualTo(before);
    }

    @Test
    void anXpAwardAtTheSameTimeIsNotLost() throws Exception {
        CompletableFuture<HttpResponse<String>> patch;
        try (Connection award = dataSource.getConnection(); Statement sql = award.createStatement()) {
            award.setAutoCommit(false);
            sql.executeUpdate("UPDATE users SET total_xp = total_xp + 50");
            patch = CompletableFuture.supplyAsync(() -> {
                try {
                    return client.patch("/api/me", Map.of("dailyBudgetMinutes", 30));
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            });
            // Waiting at the locking read, not later at the write, so the change starts from the awarded row.
            assertThat(blockedStatement()).startsWithIgnoringCase("select")
                    .containsPattern("(?i) for (no key )?update");
            assertThat(patch).isNotDone();
            award.commit();
        }

        assertThat(patch.get(10, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertThat(row()).containsEntry("total_xp", 50L).containsEntry("daily_budget_minutes", 30);
    }

    @Test
    void aSessionWhoseAccountIsGoneIsRefused() throws Exception {
        jdbc.sql("DELETE FROM users").update();

        assertError(client.get("/api/me"), 401, "UNAUTHORIZED");
        assertError(client.patch("/api/me", "{}"), 401, "UNAUTHORIZED");
    }

    /** The SQL of whatever is waiting for a lock, once something is. */
    private String blockedStatement() throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            List<String> waiting = jdbc.sql("SELECT query FROM pg_stat_activity WHERE wait_event_type = 'Lock'")
                    .query(String.class).list();
            if (!waiting.isEmpty()) {
                return waiting.getFirst();
            }
            Thread.sleep(25);
        }
        throw new AssertionError("The change never waited for the row lock");
    }

    private Map<String, Object> row() {
        return jdbc.sql("SELECT * FROM users").query().singleRow();
    }
}
