package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Task 2.4.4: 60 seconds a call, within the three minutes of its job. */
class CallTimeTest {

    private static final Instant NOW = Instant.parse("2026-03-01T10:00:00Z");

    @ParameterizedTest
    @CsvSource({"180, 60", "71, 60", "70, 60", "69, 59", "30, 20", "20, 10"})
    void aCallEndsInTimeForItsAnswerToBeSaved(int left, int allowed) {
        assertThat(CallTime.before(NOW.plusSeconds(left), NOW)).contains(Duration.ofSeconds(allowed));
    }

    @Test
    void noCallIsMadeWithTooLittleTimeLeft() {
        assertThat(CallTime.before(NOW.plusMillis(19_999), NOW)).isEmpty();
        assertThat(CallTime.before(NOW, NOW)).isEmpty();
        assertThat(CallTime.before(NOW.minusSeconds(5), NOW)).isEmpty();
    }
}
