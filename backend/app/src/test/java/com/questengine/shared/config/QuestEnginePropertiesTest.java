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
            assertThat(properties.dailyBudget().defaultMinutes()).isPositive();
            assertThat(properties.rateLimits().auth().perIp().window()).isEqualTo(Duration.ofMinutes(1));
            assertThat(properties.rateLimits().authPerEmail().requests())
                    .isGreaterThan(properties.rateLimits().auth().perUser().requests());
            assertThat(properties.rateLimits().cacheReport().perUser())
                    .isEqualTo(new QuestEngineProperties.Limit(10, Duration.ofHours(1)));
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
