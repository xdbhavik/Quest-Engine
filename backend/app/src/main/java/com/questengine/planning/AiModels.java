package com.questengine.planning;

import com.questengine.shared.config.QuestEngineProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** What the settings say about each model: its limits and what its tokens cost. */
@Component
class AiModels {

    private static final int MILLION_DIGITS = 6;

    /** The most tokens one attempt may send and receive. The model call must be made with these limits. */
    record TokenCaps(int input, int output) {
    }

    private final QuestEngineProperties.Ai settings;
    private final int maxAttempts;

    AiModels(QuestEngineProperties properties) {
        this.settings = properties.ai();
        this.maxAttempts = properties.jobs().maxAttempts();
        settings.models().forEach((name, model) -> {
            if (Math.min(model.jobInputTokens(), model.jobOutputTokens()) < maxAttempts) {
                throw new IllegalStateException("The token limits of model " + name + " leave nothing for some attempts");
            }
        });
    }

    /** The model that new jobs use. */
    String current() {
        return settings.model();
    }

    int plansPerMonth(String model) {
        return listed(model).plansPerMonth();
    }

    /** An equal share of the job's limit for each attempt, so that all of them together keep within it. */
    TokenCaps capsPerAttempt(String model) {
        QuestEngineProperties.Model listed = listed(model);
        return new TokenCaps(listed.jobInputTokens() / maxAttempts, listed.jobOutputTokens() / maxAttempts);
    }

    /** What an attempt that uses all its tokens costs, in US dollars. */
    BigDecimal maxAttemptCost(String model) {
        TokenCaps caps = capsPerAttempt(model);
        return cost(listed(model), caps.input(), caps.output());
    }

    /** The same, or empty if the model is no longer in the settings. */
    Optional<BigDecimal> currentMaxAttemptCost(String model) {
        return settings.models().containsKey(model) ? Optional.of(maxAttemptCost(model)) : Optional.empty();
    }

    /** What these tokens cost, in US dollars, or empty if the model is no longer in the settings. */
    Optional<BigDecimal> cost(String model, int tokensIn, int tokensOut) {
        return Optional.ofNullable(settings.models().get(model)).map(listed -> cost(listed, tokensIn, tokensOut));
    }

    /** Rounded up, so that many small costs are never counted as nothing. */
    private static BigDecimal cost(QuestEngineProperties.Model model, int tokensIn, int tokensOut) {
        return model.inputPrice().multiply(BigDecimal.valueOf(tokensIn))
                .add(model.outputPrice().multiply(BigDecimal.valueOf(tokensOut)))
                .movePointLeft(MILLION_DIGITS)
                .setScale(6, RoundingMode.CEILING);
    }

    private QuestEngineProperties.Model listed(String model) {
        return Optional.ofNullable(settings.models().get(model))
                .orElseThrow(() -> new IllegalStateException("Model " + model + " is not in the settings"));
    }
}
