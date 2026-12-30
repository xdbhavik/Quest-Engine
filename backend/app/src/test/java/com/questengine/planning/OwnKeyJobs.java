package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.PostgresContainer;
import com.questengine.TestData;
import com.questengine.blueprint.StartingLevel;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Jobs that a user's own key pays for, with the real connectors against a stub. We have a key for the same provider, so
 * that a test would see it stand in. The worker sleeps: a test claims, works and finishes itself.
 */
@SpringBootTest(properties = {"quest-engine.jobs.poll=1h", "quest-engine.jobs.sweep=1h",
        "quest-engine.own-keys.providers=anthropic,groq", OwnKeySecrets.ONE_IS_SET,
        "ANTHROPIC_API_KEY=key-of-ours", "GROQ_API_KEY=key-of-ours", "OPENAI_API_KEY=key-of-ours",
        "quest-engine.ai.model=anthropic/test-model",
        "quest-engine.ai.daily-spend-limit=1",
        "quest-engine.ai.models[anthropic/test-model].plans-per-month=5",
        "quest-engine.ai.models[anthropic/test-model].job-input-tokens=45000",
        "quest-engine.ai.models[anthropic/test-model].job-output-tokens=24000",
        "quest-engine.ai.models[anthropic/test-model].input-price=1",
        "quest-engine.ai.models[anthropic/test-model].output-price=10",
        "quest-engine.ai.models[groq/test-model].plans-per-month=5",
        "quest-engine.ai.models[groq/test-model].job-input-tokens=45000",
        "quest-engine.ai.models[groq/test-model].job-output-tokens=24000",
        "quest-engine.ai.models[groq/test-model].input-price=1",
        "quest-engine.ai.models[groq/test-model].output-price=10",
        "quest-engine.ai.models[openai/not-switched-on].plans-per-month=5",
        "quest-engine.ai.models[openai/not-switched-on].job-input-tokens=45000",
        "quest-engine.ai.models[openai/not-switched-on].job-output-tokens=24000",
        "quest-engine.ai.models[openai/not-switched-on].input-price=1",
        "quest-engine.ai.models[openai/not-switched-on].output-price=10"})
@Import({PostgresContainer.class, OwnKeyJobs.Beans.class})
abstract class OwnKeyJobs {

    static final String CLAUDE = "anthropic/test-model";
    static final String GROQ = "groq/test-model";

    @Autowired
    JobService jobs;
    @Autowired
    JobStore store;
    @Autowired
    GenerateHandler handler;
    @Autowired
    OwnKeys keys;
    @Autowired
    StubProvider stub;
    @Autowired
    JdbcClient jdbc;
    UUID ann;
    UUID bob;

    @TestConfiguration(proxyBeanMethods = false)
    static class Beans {

        @Bean
        StubProvider stub() {
            return new StubProvider();
        }

        @Bean
        @Primary
        ModelClient stubbedClient(SupportedModels models, StubProvider stub) {
            return new SpringAiModelClient(models, any -> stub.address());
        }

        @Bean
        @Primary
        ProviderKeyCheck stubbedCheck(StubProvider stub) {
            return new ProviderKeyCheck(any -> stub.address(), Duration.ofSeconds(10));
        }

        @Bean
        @Primary
        FakeSafety fakeSafety() {
            return new FakeSafety();
        }
    }

    @BeforeEach
    void accounts() {
        clear();
        ann = Jobs.user(jdbc, "ann");
        bob = Jobs.user(jdbc, "bob");
        stub.replies(200, ProviderAnswers.answer(AiProvider.ANTHROPIC, Drafts.valid().toString(), "end_turn"));
    }

    @AfterEach
    void clear() {
        Jobs.clearJobs(jdbc);
        TestData.truncateRoadmaps(jdbc);
        Jobs.clear(jdbc);
        stub.received().clear();
    }

    /** Saves a key as the endpoint does, and forgets the request that checked it. */
    void saveKey(UUID user, AiProvider provider, String key) {
        StubProvider.Reply before = stub.reply();
        stub.replies(200, "{}");
        keys.save(user, provider, ProviderKey.of(key));
        stub.replies(before);
        stub.received().removeIf(sent -> sent.method().equals("GET"));
    }

    UUID queueOwn(UUID user, String model) {
        return queueOwn(user, model, UUID.randomUUID().toString()).job().id();
    }

    JobService.Submission queueOwn(UUID user, String model, String requestKey) {
        return jobs.submit(user, JobKind.GENERATE, input(), requestKey, KeySource.OWN, model);
    }

    UUID queueOurs(UUID user) {
        return jobs.submit(user, JobKind.GENERATE, input(), UUID.randomUUID().toString(), KeySource.OURS, null).job()
                .id();
    }

    static JsonNode input() {
        return GenerationInput.write(
                new PlanRequest("Learn Rust", StartingLevel.BEGINNER, "en", PlanCost.FREE_ONLY, null));
    }

    Job claim() {
        return store.claim(Set.of(JobKind.GENERATE), UUID.randomUUID(), Duration.ofMinutes(1), 3).orElseThrow();
    }

    /** What the worker does with the oldest job. */
    void attempt() throws Exception {
        // As if the time to wait after a busy provider were over.
        jdbc.sql("UPDATE generation_jobs SET not_before = NULL").update();
        Job job = claim();
        assertThat(store.finish(job.id(), job.leaseOwner(), handler.handle(job), 3)).isTrue();
    }

    /** The keys that were used, in order, whichever header they came in. */
    List<String> keysUsed() {
        return stub.received().stream().map(StubProvider.Received::key).toList();
    }

    Map<String, Object> job(UUID id) {
        return jdbc.sql("SELECT * FROM generation_jobs WHERE id = ?").param(id).query().singleRow();
    }

    void assertFailed(UUID job, String code) {
        assertThat(job(job)).containsEntry("status", "FAILED").containsEntry("error_code", code);
    }
}
