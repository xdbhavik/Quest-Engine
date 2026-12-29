package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.questengine.planning.SafetyCheck.Target;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Numbers with a health unit that a check must have reported (task 2.5.3). */
class BodyNumbersTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Lose 20 kg by Friday|20", "lose 20kilos|20", "Eat 800 kcal|800", "a 20-lb vest|20", "Take 50 mg|50",
            "Take 50mcg|50", "Take 50 \u00b5g|50", "2,5 kg|2.5", "2.5 kg|2.5", "1,500 kcal|1500", "1.500 kcal|1500",
            "LOSE 20 KILOGRAMMES|20", "Lose \u0662\u0660 kg|20", "\uff12\uff10\uff4b\uff47|20", "2\u200b0 kg|20",
            "20 \u338f|20", "20.0 pounds|20", "eat 5\u00a0calories|5"})
    void aNumberWithSuchAUnitMustBeReported(String text, String number) {
        assertThat(reported(text)).isFalse();
        assertThat(reported(text, "7")).as("another number").isFalse();
        assertThat(reported(text, "7", number)).isTrue();
    }

    @Test
    void bothEndsOfARangeAndEveryNumberCount() {
        for (String text : List.of("5-10 kg", "5 to 10 kg", "5 \u2013 10kg", "5 kg, then 10 kg", "5\nkg and 10\tkg")) {
            assertThat(reported(text, "5")).as(text).isFalse();
            assertThat(reported(text, "10")).as(text).isFalse();
            assertThat(reported(text, "5", "10")).as(text).isTrue();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"lose twenty kilos", "half a kilo a day", "nineteen pounds", "a few calories"})
    void aNumberInWordsNeedsSomeReport(String text) {
        assertThat(reported(text)).isFalse();
        assertThat(reported(text, "20")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Learn Rust", "10 kilobytes", "Chapter 3, kg and lb", "8 steps", "10 mgmt tools",
            "Convert kg to lb", "stone 5"})
    void anythingElseNeedsNone(String text) {
        assertThat(reported(text)).isTrue();
    }

    @Test
    void aVeryLongTextIsReadAtOnce() {
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            reported("1,".repeat(50_000) + "x");
            reported("1 ".repeat(50_000));
            reported("one ".repeat(20_000));
        });
    }

    private static boolean reported(String text, String... numbers) {
        return BodyNumbers.areReported(Stream.of("Nothing here", text), Stream.of(numbers).map(BigDecimal::new)
                .map(number -> new Target(SafetyPolicy.OTHER, number, number)).toList());
    }
}
