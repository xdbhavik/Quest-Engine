package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Ai;
import com.questengine.shared.config.QuestEngineProperties.Jobs;
import com.questengine.shared.config.QuestEngineProperties.Model;
import com.questengine.shared.config.QuestEngineProperties.OwnKeys;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;

/** Generation is off until a model, its key and a safety review are all there (task 2.4.5). */
class GenerateHandlerTest {

    @Test
    void itIsOnOnlyWithAModelItsKeyAndASafetyReview() {
        assertThat(handler("groq/some-model", "GROQ_API_KEY", true).enabled()).isTrue();

        assertThat(handler("groq/some-model", "GROQ_API_KEY", false).enabled()).as("no safety review").isFalse();
        assertThat(handler("groq/some-model", "OPENAI_API_KEY", true).enabled()).as("another's key").isFalse();
        assertThat(handler("groq/placeholder-model", "GROQ_API_KEY", true).enabled()).as("no model").isFalse();
    }

    @Test
    void itAlsoRunsForUsersKeysAloneIfTheyAreSwitchedOn() {
        assertThat(handler("groq/a", "NO_KEY", true, List.of("groq")).enabled()).isTrue();

        assertThat(handler("groq/a", "NO_KEY", false, List.of("groq")).enabled()).as("no review").isFalse();
        assertThat(handler("groq/a", "NO_KEY", true, List.of("openai")).enabled()).as("no model").isFalse();
        assertThat(handler("groq/placeholder-model", "NO_KEY", true, List.of("groq")).enabled()).isFalse();
    }

    private static GenerateHandler handler(String name, String key, boolean reviewed) {
        return handler(name, key, reviewed, List.of());
    }

    private static GenerateHandler handler(String name, String key, boolean reviewed, List<String> ownProviders) {
        Duration any = Duration.ofMinutes(3);
        QuestEngineProperties properties = new QuestEngineProperties(null, null, null, null, null, null,
                new Jobs(3, any, any, any, any, any, any, 1, any, 1, any, any, null, any), null,
                new Ai(name, BigDecimal.TEN, Map.of(name,
                        new Model(1, 300, 300, BigDecimal.ONE, BigDecimal.ONE, null, false, null))), null,
                new OwnKeys(ownProviders, 1, any, 1, 10), null);
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        if (reviewed) {
            beans.addBean("safety", new FakeSafety());
        }
        AiModels models = new AiModels(properties);
        SupportedModels supported = new SupportedModels(properties);
        ModelChoices choices = new ModelChoices(models, supported,
                new ProviderKeys(new MockEnvironment().withProperty(key, "made-up")),
                OwnKeySecrets.cipher(1, OwnKeySecrets.ONE), properties);
        return new GenerateHandler(models, supported, choices, null, null, null, null, null,
                beans.getBeanProvider(SafetyReview.class), null, null, null, null, null);
    }
}
