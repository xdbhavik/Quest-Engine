package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static com.questengine.ApiClient.body;
import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Reading one's allowance over HTTP. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"management.server.port=0",
        "quest-engine.jobs.sweep=1h", "quest-engine.ai.models.[anthropic/placeholder-model].plans-per-month=3"})
@Import(PostgresContainer.class)
class AllowanceApiIT {

    @LocalServerPort
    private int port;
    @Autowired
    private JobService jobs;
    @Autowired
    private JobStore store;
    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jdbc.sql("DELETE FROM spring_session").update();
        Jobs.clear(jdbc);
    }

    @Test
    void aNewUserHasAllOfItAndReadingWritesNothing() throws Exception {
        HttpResponse<String> response = signIn("ann").get("/api/me/allowance");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode allowance = body(response);
        assertThat(allowance.fieldNames()).toIterable().containsExactlyInAnyOrder("limit", "used", "reserved",
                "remaining", "resetsAt");
        assertBalance(allowance, 0, 0, 3);
        assertThat(allowance.get("resetsAt").asText()).isEqualTo(YearMonth.now(ZoneOffset.UTC).plusMonths(1)
                .atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant().toString());
        assertThat(jdbc.sql("SELECT count(*) FROM ai_allowances").query(Integer.class).single()).isZero();
    }

    @Test
    void itFollowsTheUsersOwnJobsOnly() throws Exception {
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");
        submit("ann", "k1");
        submit("ann", "k2");
        Job job = store.claim(Set.of(JobKind.GENERATE), UUID.randomUUID(), Duration.ofMinutes(1), 3).orElseThrow();
        store.finish(job.id(), job.leaseOwner(), new JobOutcome.Succeeded(null), 3);

        assertBalance(body(ann.get("/api/me/allowance")), 1, 1, 1);
        assertBalance(body(bob.get("/api/me/allowance")), 0, 0, 3);

        // Last month's use is over.
        jdbc.sql("UPDATE ai_allowances SET period_start = period_start - interval '1 month'").update();
        assertBalance(body(ann.get("/api/me/allowance")), 0, 0, 3);
    }

    @Test
    void aLimitLoweredBelowWhatWasUsedLeavesNothingRatherThanLess() throws Exception {
        ApiClient ann = signIn("ann");
        submit("ann", "k1");
        jdbc.sql("UPDATE ai_allowances SET used = 7").update();

        assertBalance(body(ann.get("/api/me/allowance")), 7, 1, 0);
    }

    @Test
    void signingInIsNeeded() throws Exception {
        assertError(new ApiClient(port).get("/api/me/allowance"), 401, "UNAUTHORIZED");
    }

    private static void assertBalance(JsonNode allowance, int used, int reserved, int remaining) {
        assertThat(allowance.get("limit").asInt()).isEqualTo(3);
        assertThat(allowance.get("used").asInt()).isEqualTo(used);
        assertThat(allowance.get("reserved").asInt()).isEqualTo(reserved);
        assertThat(allowance.get("remaining").asInt()).isEqualTo(remaining);
    }

    private void submit(String username, String key) {
        UUID user = jdbc.sql("SELECT id FROM users WHERE username = ?").param(username).query(UUID.class).single();
        jobs.submit(user, JobKind.GENERATE, input("{}"), key);
    }

    private ApiClient signIn(String username) throws Exception {
        ApiClient client = new ApiClient(port);
        String email = username + "@example.com";
        String password = "correct horse battery";
        assertThat(client.post("/api/auth/register",
                Map.of("email", email, "username", username, "password", password)).statusCode()).isEqualTo(201);
        assertThat(client.post("/api/auth/login", Map.of("email", email, "password", password)).statusCode())
                .isEqualTo(200);
        return client;
    }
}
