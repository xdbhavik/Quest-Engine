package com.questengine.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.shared.config.QuestEngineProperties.Jobs;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/** Job settings that would break the lease stop startup. */
class JobSettingsTest {

    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();

    @AfterAll
    static void close() {
        FACTORY.close();
    }

    @Test
    void theShippedShapeIsValid() {
        assertThat(VALIDATOR.validate(jobs(3, Duration.ofSeconds(30), Duration.ofSeconds(10)))).isEmpty();
    }

    @Test
    void aLeaseMustBeRenewedBeforeItExpires() {
        assertThat(VALIDATOR.validate(jobs(3, Duration.ofSeconds(10), Duration.ofSeconds(10))))
                .extracting(violation -> violation.getMessage())
                .containsExactly("renew-every must be shorter than lease");
    }

    @Test
    void aJobNeedsAtLeastOneAttempt() {
        assertThat(VALIDATOR.validate(jobs(0, Duration.ofSeconds(30), Duration.ofSeconds(10)))).hasSize(1);
    }

    private static Jobs jobs(int attempts, Duration lease, Duration renewEvery) {
        return new Jobs(attempts, Duration.ofMinutes(3), lease, renewEvery, Duration.ofSeconds(10),
                Duration.ofSeconds(1), Duration.ofSeconds(5), 2, Duration.ofSeconds(5), 5, Duration.ofSeconds(60),
                Duration.ofSeconds(15), List.of(Duration.ofSeconds(5)), Duration.ofSeconds(60));
    }
}
