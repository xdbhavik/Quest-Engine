package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import com.questengine.TestData;
import com.questengine.blueprint.StartingLevel;
import com.questengine.identity.PolicyFixtures;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Jobs that are generated under the real review, with a made-up policy and model. Both parts of the policy are
 * approved, in a folder that only the test has. The worker sleeps: a test claims, works and finishes itself.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"management.server.port=0",
        "quest-engine.jobs.poll=1h", "quest-engine.jobs.sweep=1h", "quest-engine.plan-cache.enabled=true",
        "ANTHROPIC_API_KEY=key-of-ours",
        "quest-engine.own-keys.providers=anthropic", OwnKeySecrets.ONE_IS_SET,
        "quest-engine.ai.model=anthropic/test-model",
        "quest-engine.ai.models[anthropic/test-model].plans-per-month=1000",
        "quest-engine.ai.models[anthropic/test-model].job-input-tokens=45000",
        "quest-engine.ai.models[anthropic/test-model].job-output-tokens=24000",
        "quest-engine.ai.models[anthropic/test-model].input-price=1",
        "quest-engine.ai.models[anthropic/test-model].output-price=10"})
@Import({PostgresContainer.class, ReviewedJobs.Beans.class})
abstract class ReviewedJobs {

    @LocalServerPort
    int port;
    @Autowired
    JobService jobs;
    @Autowired
    JobStore store;
    @Autowired
    GenerateHandler handler;
    @Autowired
    FakeModel model;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    private OwnKeyStore ownKeys;
    @Autowired
    private KeyCipher cipher;
    UUID ann;

    @TestConfiguration(proxyBeanMethods = false)
    static class Beans {

        @Bean
        @Primary
        FakeModel fakeModel() {
            return new FakeModel();
        }
    }

    @DynamicPropertySource
    static void policy(DynamicPropertyRegistry settings) {
        try {
            Path folder = Files.createTempDirectory("test-only-safety-policy");
            SafetyFixtures files = new SafetyFixtures(folder).policy(1, SafetyFixtures.POLICY).approve(1, "policy")
                    .approve(1, "health");
            settings.add("quest-engine.safety.location", files::location);
            PolicyFixtures privacy = new PolicyFixtures(Files.createTempDirectory("test-only-privacy-policy"))
                    .approved(2, "Made-up policy.");
            settings.add("quest-engine.policy.location", privacy::location);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @BeforeEach
    void account() {
        clear();
        model.reset();
        ann = Jobs.user(jdbc, "ann");
    }

    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM cache_events").update();
        jdbc.sql("DELETE FROM cache_contributions").update();
        jdbc.sql("DELETE FROM plan_cache").update();
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jdbc.sql("DELETE FROM spring_session").update();
        Jobs.clearJobs(jdbc);
        TestData.truncateRoadmaps(jdbc);
        jdbc.sql("DELETE FROM daily_activity_log").update();
        Jobs.clear(jdbc);
    }

    /** As if she had agreed to share a day ago. */
    void annShares() {
        jdbc.sql("INSERT INTO policy_acceptances (user_id, version) VALUES (?, 2)").param(ann).update();
        jdbc.sql("UPDATE users SET cache_sharing_since = now() - interval '1 day' WHERE id = ?").param(ann).update();
    }

    /** A new account that has accepted the made-up privacy policy. */
    ApiClient signIn(String username) throws Exception {
        ApiClient client = new ApiClient(port);
        String email = username + "@example.com";
        String password = "correct horse battery";
        assertThat(client.post("/api/auth/register", Map.of("email", email, "username", username, "password", password,
                "acceptedPolicyVersion", 2)).statusCode()).isEqualTo(201);
        assertThat(client.post("/api/auth/login", Map.of("email", email, "password", password)).statusCode())
                .isEqualTo(200);
        return client;
    }

    UUID id(String username) {
        return jdbc.sql("SELECT id FROM users WHERE username = ?").param(username).query(UUID.class).single();
    }

    static PlanRequest request(String topic, String wishes) {
        return new PlanRequest(topic, StartingLevel.BEGINNER, "en", PlanCost.FREE_ONLY, wishes);
    }

    UUID queue(PlanRequest request) {
        return queue(ann, request);
    }

    UUID queue(UUID user, PlanRequest request) {
        return jobs.submit(user, JobKind.GENERATE, GenerationInput.write(request), UUID.randomUUID().toString()).job()
                .id();
    }

    /** The job of a plan that this user can accept. */
    UUID preview(String username, AskedSchedule schedule) throws Exception {
        ObjectNode input = GenerationInput.write(request("Learn Rust", null));
        schedule.write(input);
        UUID job = jobs.submit(id(username), JobKind.GENERATE, input, UUID.randomUUID().toString()).job().id();
        attempt();
        assertThat(job(job)).containsEntry("status", "SUCCEEDED").containsEntry("preview_state", "OPEN");
        return job;
    }

    /** Another browser with the same session, as a client is not made for several threads. */
    ApiClient again(ApiClient client) {
        return new ApiClient(port).setCookie(ApiClient.SESSION, client.cookie(ApiClient.SESSION))
                .setCookie(ApiClient.CSRF_COOKIE, client.cookie(ApiClient.CSRF_COOKIE));
    }

    /** Runs them at the same moment, and returns what each came to, in order. */
    static <T> List<T> together(List<Callable<T>> work) throws Exception {
        CyclicBarrier start = new CyclicBarrier(work.size());
        try (var executor = Executors.newFixedThreadPool(work.size())) {
            List<T> results = new ArrayList<>();
            for (Future<T> done : executor.invokeAll(work.stream().<Callable<T>>map(one -> () -> {
                start.await();
                return one.call();
            }).toList(), 60, TimeUnit.SECONDS)) {
                results.add(done.get());
            }
            return results;
        }
    }

    /** As if the provider had accepted it. */
    void saveKey(UUID user, String key) {
        ownKeys.save(user, AiProvider.ANTHROPIC, cipher.seal(user, AiProvider.ANTHROPIC, ProviderKey.of(key)),
                ownKeys.changes(user, AiProvider.ANTHROPIC)).orElseThrow();
    }

    /** What the worker does with the oldest job. */
    void attempt() throws Exception {
        jdbc.sql("UPDATE generation_jobs SET not_before = NULL").update();
        Job job = claim();
        assertThat(store.finish(job.id(), job.leaseOwner(), handler.handle(job), 3)).isTrue();
    }

    Job claim() {
        return store.claim(Set.of(JobKind.GENERATE), UUID.randomUUID(), Duration.ofMinutes(1), 3).orElseThrow();
    }

    /** Which calls were made, in order. */
    List<ModelStep> steps() {
        return model.calls().stream().map(Findings::step).toList();
    }

    Map<String, Object> job(UUID id) {
        return jdbc.sql("SELECT * FROM generation_jobs WHERE id = ?").param(id).query().singleRow();
    }

    int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }

    int reserved() {
        return jdbc.sql("SELECT coalesce(sum(reserved), 0) FROM ai_allowances").query(Integer.class).single();
    }

    /** Each attempt: outcome, tokens in and out, cost, and whether the cost is estimated. */
    List<String> usage() {
        return jdbc.sql("SELECT outcome, tokens_in, tokens_out, cost, estimated FROM ai_usage ORDER BY attempt")
                .query((row, n) -> row.getString(1) + " " + row.getString(2) + " " + row.getString(3) + " "
                        + row.getBigDecimal(4) + " " + row.getBoolean(5))
                .list();
    }
}
