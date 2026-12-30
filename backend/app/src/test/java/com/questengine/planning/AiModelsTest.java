package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Ai;
import com.questengine.shared.config.QuestEngineProperties.Jobs;
import com.questengine.shared.config.QuestEngineProperties.Model;
import com.questengine.shared.config.QuestEngineProperties.Safety;
import com.questengine.shared.config.QuestEngineProperties.Tokens;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Token limits and costs, worked out from the settings. */
class AiModelsTest {

    @Test
    void aJobsLimitIsSharedOutBetweenItsAttemptsAndNeverExceeded() {
        AiModels models = models(new Model(10, 100, 3002, new BigDecimal("3"), new BigDecimal("15"), null, false, null));

        assertThat(models.caps("m", ModelStep.DRAFT)).isEqualTo(new AiModels.TokenCaps(33, 1000));
        assertThat(models.caps("m", ModelStep.REQUEST_CHECK)).isEqualTo(new AiModels.TokenCaps(500, 40));
        assertThat(models.caps("m", ModelStep.DRAFT_CHECK)).isEqualTo(new AiModels.TokenCaps(700, 60));
        // (33 + 500 + 700) x 3 + (1000 + 40 + 60) x 15, for a million of each.
        assertThat(models.maxAttemptCost("m")).as("the draft and both checks").isEqualByComparingTo("0.020199");
    }

    @Test
    void aCostIsRoundedUpToAMillionthOfADollar() {
        AiModels models = models(new Model(10, 100, 100, new BigDecimal("0.1"), new BigDecimal("0.4"), null, false, null));

        assertThat(models.cost("m", 1, 0)).hasValueSatisfying(
                cost -> assertThat(cost).isEqualByComparingTo("0.000001"));
        assertThat(models.cost("m", 0, 0)).hasValueSatisfying(cost -> assertThat(cost).isZero());
        assertThat(models.cost("m", Integer.MAX_VALUE, Integer.MAX_VALUE)).hasValueSatisfying(
                cost -> assertThat(cost).isEqualByComparingTo("1073.741824"));
    }

    @Test
    void aModelNoLongerListedHasNoPriceAndNoLimits() {
        AiModels models = models(new Model(10, 100, 100, BigDecimal.ONE, BigDecimal.ONE, null, false, null));

        assertThat(models.cost("old", 1, 1)).isEmpty();
        assertThatThrownBy(() -> models.caps("old", ModelStep.DRAFT)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aLimitTooSmallForEveryAttemptStopsStartup() {
        assertThatThrownBy(() -> models(new Model(10, 100, 2, BigDecimal.ONE, BigDecimal.ONE, null, false, null)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("leave nothing");
    }

    private static AiModels models(Model model) {
        Duration any = Duration.ofSeconds(1);
        return new AiModels(new QuestEngineProperties(null, null, null, null, null, null,
                new Jobs(3, any, any, any, any, any, any, 1, any, 1, any, any, null, any), null,
                new Ai("m", BigDecimal.TEN, Map.of("m", model)), null, null, new Safety("", new Tokens(500, 40), new Tokens(700, 60)), null));
    }
}
