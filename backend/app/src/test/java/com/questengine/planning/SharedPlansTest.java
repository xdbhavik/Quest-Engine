package com.questengine.planning;

import static com.questengine.planning.Plans.plan;
import static com.questengine.planning.Plans.shareable;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import com.questengine.TestData;
import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.StartingLevel;
import com.questengine.identity.PolicyFixtures;
import com.questengine.identity.SystemAccount;
import java.nio.file.Path;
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
import org.springframework.context.ApplicationEventPublisher;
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
    /** What a new account sends while the made-up policy of {@link #approvedPolicy} is in force. */
    static final Map<String, Object> ACCEPTED = Map.of("acceptedPolicyVersion", 2);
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
    ApplicationEventPublisher publisher;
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

    /** Shows a copy to its owner, as accepting it does, for tests of what comes after that. */
    UUID shown(UUID roadmap) {
        assertThat(jdbc.sql("UPDATE roadmaps SET preview = false WHERE id = ? AND preview").param(roadmap).update())
                .isOne();
        return roadmap;
    }

    static SafetyApproval approved(PlanBlueprint plan) {
        return new SafetyApproval(plan, VERSIONS.safety());
    }

    static PlanGenerated event(UUID job, PlanBlueprint plan, SafetyApproval approval) {
        return new PlanGenerated(job, shareable(RUST), VERSIONS, plan, approval);
    }

    void publish(UUID job, PlanBlueprint plan, SafetyApproval approval) {
        transaction.executeWithoutResult(status -> publisher.publishEvent(event(job, plan, approval)));
    }

    /** A generation that has succeeded. */
    UUID job(String username) {
        UUID user = idOf(username);
        return jdbc.sql("INSERT INTO generation_jobs (user_id, model, key_source, allowance_id, attempt_cost_max, kind, "
                        + "status, input_json, client_request_key, deadline_at) "
                        + "VALUES (?, 'made-up', 'OURS', ?, 0.5, 'GENERATE', 'SUCCEEDED', '{}', ?, "
                        + "now() + interval '1 minute') RETURNING id")
                .params(user, Jobs.allowance(jdbc, user, 0), UUID.randomUUID().toString()).query(UUID.class).single();
    }

    ApiClient optedIn(String username) throws Exception {
        ApiClient client = signIn(username, ACCEPTED);
        assertThat(share(client, true)).isEqualTo(204);
        return client;
    }

    static int share(ApiClient client, boolean enabled) throws Exception {
        return client.put("/api/me/cache-sharing", Map.of("enabled", enabled)).statusCode();
    }

    static String approvedPolicy(Path folder) {
        return new PolicyFixtures(folder).approved(1, "Made-up text 1.").approved(2, "Made-up text 2.").location();
    }

    UUID idOf(String username) {
        return jdbc.sql("SELECT id FROM users WHERE username = ?").param(username).query(UUID.class).single();
    }

    void blocked() {
        blocked(1);
    }

    /** Waits until this many statements wait for a lock. */
    void blocked(int statements) {
        try {
            Await.until(statements + " statements to wait for a lock", () -> jdbc.sql(
                    "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'")
                    .query(Integer.class).single() >= statements);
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
