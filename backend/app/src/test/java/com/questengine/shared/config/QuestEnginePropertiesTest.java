package com.questengine.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** Loads the real application.yml, so a bad default fails here too. */
class QuestEnginePropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(Config.class);

    @Test
    void defaultsMatchThePlan() {
        runner.run(context -> {
            QuestEngineProperties properties = context.getBean(QuestEngineProperties.class);
            assertThat(properties.graph().maxNodes()).isEqualTo(200);
            assertThat(properties.graph().maxEdges()).isEqualTo(1000);
            assertThat(properties.requestSize().defaultMax().toBytes()).isEqualTo(64 * 1024);
            assertThat(properties.requestSize().draftMax().toBytes()).isEqualTo(4 * 1024 * 1024);
            assertThat(properties.planCache().enabled()).as("nothing is shared by default").isFalse();
            assertThat(properties.planCache().expiry()).isEqualTo(Duration.ofDays(90));
            assertThat(properties.preview().lifetime()).isEqualTo(Duration.ofDays(7));
            assertThat(properties.ownKeys().providers()).as("nobody can save a key by default").isEmpty();
            assertThat(properties.ownKeys().openJobs()).isEqualTo(1);
            assertThat(properties.ownKeys().plansPerDay()).isEqualTo(10);
            assertThat(properties.jobs().retryDelays()).containsExactly(Duration.ofSeconds(5), Duration.ofSeconds(20));
            assertThat(properties.jobs().retryAfterMax()).isEqualTo(Duration.ofSeconds(60));
            assertThat(properties.dailyBudget().defaultMinutes()).isPositive();
            assertThat(properties.rateLimits().auth().perIp().window()).isEqualTo(Duration.ofMinutes(1));
            assertThat(properties.rateLimits().authPerEmail().requests())
                    .isGreaterThan(properties.rateLimits().auth().perUser().requests());
            assertThat(properties.rateLimits().generation().perIp())
                    .isEqualTo(new QuestEngineProperties.Limit(20, Duration.ofHours(1)));
            assertThat(properties.rateLimits().generation().perUser())
                    .isEqualTo(new QuestEngineProperties.Limit(5, Duration.ofHours(1)));
            assertThat(properties.rateLimits().cacheReport().perUser())
                    .isEqualTo(new QuestEngineProperties.Limit(10, Duration.ofHours(1)));
        });
    }

    /** From the shipped file alone, since the test settings raise these limits. */
    @Test
    void theAllowanceIsTheApprovedPlaceholder() {
        runner.withSystemProperties("spring.config.location=classpath:/application.yml").run(context -> {
            QuestEngineProperties.Ai ai = context.getBean(QuestEngineProperties.class).ai();
            assertThat(ai.dailySpendLimit()).isEqualByComparingTo("5");
            assertThat(ai.models()).containsOnlyKeys(ai.model());
            assertThat(ai.models().get(ai.model()).plansPerMonth()).isEqualTo(10);
        });
    }

    @Test
    void anotherModelCanBeAddedAndUsed() {
        String model = "quest-engine.ai.models.[vendor/model-1.5].";
        runner.withPropertyValues("quest-engine.ai.model=vendor/model-1.5", model + "plans-per-month=3",
                model + "job-input-tokens=100", model + "job-output-tokens=200", model + "input-price=0.25",
                model + "output-price=1.5").run(context -> {
                    QuestEngineProperties.Ai ai = context.getBean(QuestEngineProperties.class).ai();
                    assertThat(ai.models().get(ai.model()).plansPerMonth()).isEqualTo(3);
                });
    }

    @Test
    void valuesCanBeOverridden() {
        runner.withPropertyValues("quest-engine.graph.max-nodes=50").run(context ->
                assertThat(context.getBean(QuestEngineProperties.class).graph().maxNodes()).isEqualTo(50));
    }

    @ParameterizedTest
    @CsvSource({
            "catalog.location, ' ', catalog.location",
            "policy.location, ' ', policy.location",
            "plan-cache.expiry, 0s, planCache.expiry",
            "preview.lifetime, 0s, preview.lifetime",
            "graph.max-nodes, 0, graph.maxNodes",
            "graph.max-edges, -1, graph.maxEdges",
            "request-size.default-max, 0B, requestSize.positive",
            "request-size.draft-max, -1B, requestSize.positive",
            "daily-budget.default-minutes, 0, dailyBudget.defaultMinutes",
            "daily-budget.default-minutes, 1441, dailyBudget.defaultMinutes",
            "rate-limits.auth.per-ip.requests, 0, rateLimits.auth.perIp.requests",
            "rate-limits.auth-per-email.requests, 0, rateLimits.authPerEmail.requests",
            "rate-limits.auth-per-email.window, 0s, rateLimits.authPerEmail.window",
            "rate-limits.export.per-user.window, 0s, rateLimits.export.perUser.window",
            "rate-limits.cache-report.per-user.requests, 0, rateLimits.cacheReport.perUser.requests",
            "rate-limits.ai-key.per-user.requests, 0, rateLimits.aiKey.perUser.requests",
            "generation.min-nodes, 31, generation.ordered",
            "generation.max-node-minutes, 0, generation.maxNodeMinutes",
            "generation.resource-hosts[0], '*', generation.resourceHosts[0]",
            "generation.resource-hosts[0], 'https://example.org', generation.resourceHosts[0]",
            "own-keys.secret-version, 0, ownKeys.secretVersion",
            "own-keys.secret-version, 100, ownKeys.secretVersion",
            "own-keys.rotate-every, 0s, ownKeys.rotateEvery",
            "own-keys.open-jobs, 0, ownKeys.openJobs",
            "own-keys.plans-per-day, 0, ownKeys.plansPerDay",
            "ai.model, other, model must be one of models",
            "ai.daily-spend-limit, -1, ai.dailySpendLimit",
            "ai.models.[anthropic/placeholder-model].plans-per-month, 0, plansPerMonth",
            "ai.models.[anthropic/placeholder-model].job-input-tokens, 0, jobInputTokens",
            "ai.models.[anthropic/placeholder-model].job-output-tokens, 0, jobOutputTokens",
            "ai.models.[anthropic/placeholder-model].input-price, 0, inputPrice",
            "ai.models.[anthropic/placeholder-model].output-price, -1, outputPrice",
    })
    void invalidValuesStopStartup(String key, String value, String field) {
        runner.withPropertyValues("quest-engine." + key + "=" + value).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining(field);
        });
    }

    @Test
    void wrongTypeStopsStartup() {
        runner.withPropertyValues("quest-engine.graph.max-nodes=many")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void missingValuesStopStartup() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(Config.class)
                .withPropertyValues("quest-engine.graph.max-nodes=200")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .hasMessageContaining("dailyBudget").hasMessageContaining("rateLimits")
                            .hasMessageContaining("requestSize");
                });
    }

    @Configuration
    @EnableConfigurationProperties(QuestEngineProperties.class)
    static class Config {
    }
}
