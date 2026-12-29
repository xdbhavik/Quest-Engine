package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Ai;
import com.questengine.shared.config.QuestEngineProperties.Jobs;
import com.questengine.shared.config.QuestEngineProperties.Model;
import java.math.BigDecimal;
import java.time.Duration;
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

    private static GenerateHandler handler(String name, String key, boolean reviewed) {
        Duration any = Duration.ofMinutes(3);
        QuestEngineProperties properties = new QuestEngineProperties(null, null, null, null, null, null,
                new Jobs(3, any, any, any, any, any, any, 1, any, 1, any, any), null,
                new Ai(name, BigDecimal.TEN, Map.of(name,
                        new Model(1, 300, 300, BigDecimal.ONE, BigDecimal.ONE, null, false, null))), null, null);
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        if (reviewed) {
            beans.addBean("safety", new FakeSafety());
        }
        return new GenerateHandler(new AiModels(properties), new SupportedModels(properties),
                new ProviderKeys(new MockEnvironment().withProperty(key, "made-up")), null, null, null, null,
                beans.getBeanProvider(SafetyReview.class), null, null, null, null);
    }
}
