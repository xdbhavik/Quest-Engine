package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** Tasks 2.4.4 and 2.5.2: 60 seconds for a draft and 15 for a check, within the three minutes of their job. */
class CallTimeTest {

    @ParameterizedTest
    @CsvSource({"REQUEST_CHECK, 180, 15", "REQUEST_CHECK, 50, 15",
            "DRAFT, 180, 60", "DRAFT, 86, 60", "DRAFT, 85, 60", "DRAFT, 84, 59", "DRAFT, 45, 20", "DRAFT, 35, 10",
            "DRAFT_CHECK, 180, 15", "DRAFT_CHECK, 25, 15", "DRAFT_CHECK, 24, 14", "DRAFT_CHECK, 15, 5"})
    void aCallEndsInTimeForWhatFollowsIt(ModelStep step, int left, int allowed) {
        assertThat(CallTime.within(step, Duration.ofSeconds(left))).contains(Duration.ofSeconds(allowed));
    }

    @ParameterizedTest
    @CsvSource({"REQUEST_CHECK, 49999", "DRAFT, 34999", "DRAFT_CHECK, 14999"})
    void noCallIsMadeWithTooLittleTimeLeft(ModelStep step, int left) {
        assertThat(CallTime.within(step, Duration.ofMillis(left))).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(ModelStep.class)
    void noCallIsMadeAfterTheDeadline(ModelStep step) {
        assertThat(CallTime.within(step, Duration.ZERO)).isEmpty();
        assertThat(CallTime.within(step, Duration.ofSeconds(-5))).isEmpty();
    }

    /** Whatever each call takes of its time, the next may still be made. */
    @Test
    void anAttemptThatBeginsInTimeCanBeFinished() {
        Duration left = CallTime.LAST_START;
        for (ModelStep step : ModelStep.values()) {
            left = left.minus(CallTime.within(step, left).orElseThrow());
        }
        assertThat(left).isGreaterThanOrEqualTo(Duration.ofSeconds(10));
    }
}
