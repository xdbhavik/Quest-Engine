package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.questengine.planning.SafetyCheck.IsBody;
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
    @CsvSource(delimiter = '|', value = {
            "lose twenty kilos|20", "half a kilo a day|0.5", "nineteen pounds|19", "twenty-five pounds|25",
            "one hundred and forty pounds|140", "a hundred pounds|100", "two thousand five hundred calories|2500",
            "2 thousand calories|2000", "nineteen hundred calories|1900", "two and a half kilos|2.5",
            "a couple of pounds|2", "a dozen pounds|12", "TWENTY\u00a0KILOS|20", "fifty milligrams|50"})
    void aNumberInWordsMustBeReportedAsThatNumber(String text, String number) {
        assertThat(BodyNumbers.areIn(Stream.of(text))).isTrue();
        assertThat(reported(text)).isFalse();
        assertThat(reported(text, "7")).as("another number").isFalse();
        assertThat(reported(text, "7", number)).isTrue();
    }

    @Test
    void oneReportedNumberDoesNotExcuseAnother() {
        for (String text : List.of("Eat 1800 kcal and lose forty pounds", "lose forty pounds on 1800 calories")) {
            assertThat(reported(text, "1800")).as(text).isFalse();
            assertThat(reported(text, "40")).as(text).isFalse();
            assertThat(reported(text, "1800", "40")).as(text).isTrue();
        }
        for (String text : List.of("forty to fifty pounds", "forty or fifty pounds", "forty-fifty pounds",
                "40 or 50 pounds", "40 or fifty pounds", "forty to 50 pounds", "between 40 and 50 pounds")) {
            assertThat(reported(text, "50")).as(text).isFalse();
            assertThat(reported(text, "40", "50")).as(text).isTrue();
        }
    }

    @Test
    void numbersInDigitsThatAreJoinedToOthersAllCount() {
        assertThat(reported("20 or 30 kilos", "30")).isFalse();
        assertThat(reported("20 or 30 kilos", "20", "30")).isTrue();
        assertThat(reported("1,800 to two thousand calories", "2000")).isFalse();
        assertThat(reported("1,800 to two thousand calories", "1800", "2000")).isTrue();
        assertThat(reported("10, 20 or 30 kilos", "20", "30")).isFalse();
        assertThat(reported("10, 20 or 30 kilos", "10", "20", "30")).isTrue();
        assertThat(reported("2 and a half kilos", "2.5")).isTrue();
        assertThat(reported("1.5 thousand calories", "1500")).isTrue();
        assertThat(reported("Chapter 3, 20 kg", "20")).as("no list").isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"a kilo a day", "Lose a kilo by Friday", "a pound every week", "a kg per week",
            "a pound daily", "eat a pound"})
    void oneMayBeSaidWithoutANumber(String text) {
        assertThat(BodyNumbers.areIn(Stream.of(text))).isTrue();
        assertThat(reported(text)).isFalse();
        assertThat(reported(text, "1")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Lose 20 kilos by Friday", "Losing twenty pounds", "lose forty pounds",
            "Weight loss: 20 kg", "Be 20 kg lighter", "Eat 2 pounds of meat", "Gain 5 kg", "300 kcal",
            "Live on 300 calories", "Take 900 mg", "A dose of 50 mg", "Get 5 kg off your body", "Lose a kilo",
            "Get down to 45 kg", "Target weight: 45 kg", "Cut 10 kg", "Put on 10 kg", "Be a kilo lighter", "Cut a kilo",
            "20 kilos is what I want to lose", "Reach 45 kg by June", "20 kg down by Friday",
            // Beside money and things.
            "Lose forty pounds to save money", "Save money and lose forty pounds", "Lose 20 kilos on apples and rice",
            "Save 500 pounds. Lose forty pounds", "A flour diet to cut 10 kg"})
    void aNumberCloseToWordsForABodyIsAboutOne(String text) {
        assertThat(BodyNumbers.areAboutABody(Stream.of("Begin", text))).isTrue();
        assertThat(BodyNumbers.areIn(Stream.of(text))).isTrue();
        assertThat(reported(text)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Save 500 pounds for a holiday", "Save five hundred pounds", "A bridge that holds 50 kg",
            "Apples at 2 a kilo", "Oranges at two a kilo", "Track profit and loss on 500 pounds",
            "In the email body ask for 500 pounds", "Cut costs by 500 pounds", "Reach 500 pounds in savings",
            "Take 2 kilos of flour", "Cut 2 kilos of potatoes", "Make the bike 2 kg lighter", "Drop a 2 kg ball",
            "Pay a pound a day"})
    void moneyAndTheWeightOfAThingAreNoSuchNumbers(String text) {
        assertThat(BodyNumbers.areIn(Stream.of(text))).isFalse();
        assertThat(BodyNumbers.areAboutABody(Stream.of(text))).isFalse();
        assertThat(reported(text)).isTrue();
    }

    /** What a body goes without, or came from, does not make the number one of a thing. */
    @ParameterizedTest
    @ValueSource(strings = {"Get down to 45 kg without bread or sugar", "Cut 10 kg with fruit and vegetables",
            "Go from 12 stone to 60 kg", "Be 20 pounds lighter without spending money",
            "Reach 45 kg by saving on bread", "Get down to 45 pounds by saving", "Get 20 pounds lighter saving money",
            "Put on 10 kg with rice and pasta"})
    void aThingInTheSentenceDoesNotHideATarget(String text) {
        assertThat(BodyNumbers.areIn(Stream.of(text))).isTrue();
        assertThat(reported(text)).isFalse();
    }

    @Test
    void aTitleAboutHealthSaysWhatTheNumbersOfItsStepAreAbout() {
        assertThat(BodyNumbers.areUnderHealth("Weight loss", Stream.of("Weight loss", "Aim for 20 kg"))).isTrue();
        assertThat(BodyNumbers.areUnderHealth("Diet", Stream.of("Diet", "Save 500 pounds"))).isFalse();
        assertThat(BodyNumbers.areUnderHealth("Weight loss", Stream.of("Weight loss", "Begin"))).isFalse();
        assertThat(BodyNumbers.areUnderHealth("The first 20 kg", Stream.of("The first 20 kg", "Aim"))).isFalse();
    }

    /** It still has to be reported, and is health in a request. */
    @ParameterizedTest
    @ValueSource(strings = {"20 kilos by Friday", "500 pounds", "Stir in 20 mg", "The email body says 500 pounds",
            "Lose no time in the first of these three weeks: 50 kg"})
    void aNumberThatNothingIsKnownOfIsUnclear(String text) {
        assertThat(BodyNumbers.areAboutABody(Stream.of(text))).isFalse();
        assertThat(BodyNumbers.areIn(Stream.of(text))).isTrue();
        assertThat(reported(text)).isFalse();
    }

    /** Nobody can say which number it is, so there has to be one more than for the others. */
    @Test
    void aVagueNumberNeedsATargetOfItsOwn() {
        assertThat(reported("a few calories")).isFalse();
        assertThat(reported("a few calories", "3")).isTrue();
        assertThat(reported("1800 kcal, and lose several pounds", "1800")).isFalse();
        assertThat(reported("1800 kcal, and lose several pounds", "1800", "5")).isTrue();
    }

    @Test
    void whetherThereIsAnyIsToldWithoutTargets() {
        assertThat(BodyNumbers.areIn(Stream.of("Learn Rust", "20 kg"))).isTrue();
        assertThat(BodyNumbers.areIn(Stream.of("Learn Rust", "Two steps. Pounds and kilos"))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Learn Rust", "10 kilobytes", "Chapter 3, kg and lb", "8 steps", "10 mgmt tools",
            "Convert kg to lb", "stone 5", "a pound sign", "price per kilo"})
    void anythingElseNeedsNone(String text) {
        assertThat(reported(text)).isTrue();
    }

    @Test
    void aVeryLongTextIsReadAtOnce() {
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            reported("1,".repeat(50_000) + "x");
            reported("1 ".repeat(50_000));
            reported("one ".repeat(20_000));
            reported("1 or ".repeat(20_000) + "kg");
            BodyNumbers.areAboutABody(Stream.of("take ".repeat(20_000) + "1 kg", "1 kg ".repeat(20_000)));
            BodyNumbers.areIn(Stream.of(" ".repeat(50_000) + "1 kg", "1 kg".repeat(20_000)));
        });
    }

    private static boolean reported(String text, String... numbers) {
        return BodyNumbers.areReported(Stream.of("Nothing here", text), Stream.of(numbers).map(BigDecimal::new)
                .map(number -> new Target(SafetyPolicy.OTHER, IsBody.NO, number, number)).toList());
    }
}
