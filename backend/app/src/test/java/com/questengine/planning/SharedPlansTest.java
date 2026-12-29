package com.questengine.planning;

import static com.questengine.planning.Plans.plan;
import static com.questengine.planning.Plans.shareable;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import com.questengine.TestData;
import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.StartingLevel;
import com.questengine.identity.SystemAccount;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;

/** What the tests of serving, sharing and removing plans share: the cache switched on, over real PostgreSQL. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "quest-engine.plan-cache.enabled=true"})
@Import(PostgresContainer.class)
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
abstract class SharedPlansTest {

    static final PlanVersions VERSIONS = new PlanVersions("model-1", "gen-1", "val-1", "safe-1");
    static final PlanRequest RUST = rust("Learn Rust");
    private static final String PASSWORD = "correct horse battery";

    @LocalServerPort
    int port;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    TransactionTemplate transaction;
    @Autowired
    PlanCache cache;
    @Autowired
    private SystemAccount systemAccount;

    @BeforeEach
    @AfterEach
    void clear() {
        TestData.truncateRoadmaps(jdbc);
        jdbc.sql("DELETE FROM cache_events").update();
        jdbc.sql("DELETE FROM plan_cache").update();
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        Jobs.clear(jdbc);
        jdbc.sql("DELETE FROM spring_session").update();
        systemAccount.ensure();
    }

    static PlanRequest rust(String topic) {
        return new PlanRequest(topic, StartingLevel.BEGINNER, "en", PlanCost.ANY, null);
    }

    /** An entry for {@link #RUST} that nobody is recorded for. */
    UUID entry() {
        return entry(plan());
    }

    UUID entry(PlanBlueprint plan) {
        return transaction.execute(status -> cache.add(shareable(RUST), VERSIONS, shareable(plan))).orElseThrow();
    }

    ApiClient signIn(String username) throws Exception {
        return signIn(username, Map.of());
    }

    ApiClient signIn(String username, Map<String, Object> more) throws Exception {
        ApiClient client = new ApiClient(port);
        Map<String, Object> account = new HashMap<>(more);
        account.putAll(Map.of("email", username + "@example.com", "username", username, "password", PASSWORD));
        assertThat(client.post("/api/auth/register", account).statusCode()).isEqualTo(201);
        assertThat(client.post("/api/auth/login",
                Map.of("email", username + "@example.com", "password", PASSWORD)).statusCode()).isEqualTo(200);
        return client;
    }

    UUID idOf(String username) {
        return jdbc.sql("SELECT id FROM users WHERE username = ?").param(username).query(UUID.class).single();
    }

    /** Waits until another transaction waits for a lock, held here. */
    void blocked() {
        try {
            Await.until("a statement to wait for a lock", () -> jdbc.sql(
                    "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'")
                    .query(Integer.class).single() > 0);
        } catch (InterruptedException ex) {
            throw new IllegalStateException(ex);
        }
    }

    int events(String kind) {
        return count("cache_events WHERE kind = '" + kind + "'");
    }

    int count(String from) {
        return jdbc.sql("SELECT count(*) FROM " + from).query(Integer.class).single();
    }
}
