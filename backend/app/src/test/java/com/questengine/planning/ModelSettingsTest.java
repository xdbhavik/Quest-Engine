package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.planning.SupportedModels.SupportedModel;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Ai;
import com.questengine.shared.config.QuestEngineProperties.Model;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

/** Models and keys as the settings give them (task 2.4.1). */
class ModelSettingsTest {

    @Test
    void aNameIsAProviderAndItsOwnNameForTheModel() {
        SupportedModel model = models("anthropic/family/some-model", null).find("anthropic/family/some-model")
                .orElseThrow();

        assertThat(model.provider()).isEqualTo(AiProvider.ANTHROPIC);
        assertThat(model.id()).isEqualTo("family/some-model");
        assertThat(models("anthropic/a", null).find("anthropic/b")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"some-model", "nobody/some-model", "/some-model", "anthropic/", "Anthropic/some-model"})
    void anUnknownProviderStopsStartup(String name) {
        assertThatThrownBy(() -> models(name, null)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anEffortThatCannotBeSentStopsStartup() {
        assertThatThrownBy(() -> models("anthropic/a", "low")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("reasoning effort");
    }

    @Test
    void noKeyIsNeededToStartAndAnEmptyOneIsNone() {
        assertThat(new ProviderKeys(new MockEnvironment()).haveOurs(AiProvider.ANTHROPIC)).isFalse();
        assertThat(keys("  ").haveOurs(AiProvider.ANTHROPIC)).isFalse();
        assertThat(keys("  ").forJob(null, AiProvider.ANTHROPIC)).isEmpty();
    }

    @Test
    void aKeyIsFoundUnderItsNameWithoutTheSpaceAroundIt() {
        assertThat(keys(" abc\n").haveOurs(AiProvider.ANTHROPIC)).isTrue();
        assertThat(keys(" abc\n").forJob(null, AiProvider.ANTHROPIC).orElseThrow().getValue()).isEqualTo("abc");
    }

    @Test
    void aBrokenKeyStopsStartupWithoutBeingShown() {
        assertThatThrownBy(() -> keys("marker one")).isInstanceOf(IllegalStateException.class).hasNoCause()
                .hasMessageContaining("ANTHROPIC_API_KEY")
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain("marker"));
    }

    @Test
    void openRouterNeedsItsUpstreamAndTheOthersHaveNone() {
        assertThat(models("openrouter/family/a:free", "low", "some-host").find("openrouter/family/a:free")
                .orElseThrow().id()).isEqualTo("family/a:free");
        assertThatThrownBy(() -> models("openrouter/family/a", null, null)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("needs an upstream");
        assertThatThrownBy(() -> models("groq/a", null, "some-host")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cannot have an upstream");
    }

    @Test
    void eachProviderHasAKeyOfItsOwn() {
        ProviderKeys keys = new ProviderKeys(new MockEnvironment().withProperty("GROQ_API_KEY", "g"));

        assertThat(AiProvider.values()).filteredOn(keys::haveOurs).containsExactly(AiProvider.GROQ);
    }

    private static ProviderKeys keys(String value) {
        return new ProviderKeys(new MockEnvironment().withProperty("ANTHROPIC_API_KEY", value));
    }

    private static SupportedModels models(String name, String effort) {
        return models(name, effort, null);
    }

    private static SupportedModels models(String name, String effort, String upstream) {
        Model model = new Model(10, 1000, 1000, BigDecimal.ONE, BigDecimal.ONE, effort, false,
                upstream);
        return new SupportedModels(new QuestEngineProperties(null, null, null, null, null, null, null, null,
                new Ai(name, BigDecimal.TEN, Map.of(name, model)), null, null));
    }
}
