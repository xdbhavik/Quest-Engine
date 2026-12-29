package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Task 2.4.4: 60 seconds a call, within the three minutes of its job. */
class CallTimeTest {

    @ParameterizedTest
    @CsvSource({"180, 60", "71, 60", "70, 60", "69, 59", "30, 20", "20, 10"})
    void aCallEndsInTimeForItsAnswerToBeSaved(int left, int allowed) {
        assertThat(CallTime.within(Duration.ofSeconds(left))).contains(Duration.ofSeconds(allowed));
    }

    @Test
    void noCallIsMadeWithTooLittleTimeLeft() {
        assertThat(CallTime.within(Duration.ofMillis(19_999))).isEmpty();
        assertThat(CallTime.within(Duration.ZERO)).isEmpty();
        assertThat(CallTime.within(Duration.ofSeconds(-5))).isEmpty();
    }
}
