package com.questengine.blueprint;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PlainTextTest {

    private static final int MAX = 120;

    @ParameterizedTest
    @ValueSource(strings = {
            "<script>alert(1)</script>",
            "<img src=x onerror=alert(1)>",
            "Learn vector<int> & \"maps\"",
            "&lt;b&gt;",
            "नमस्ते 🎯",
    })
    void markupAndOrdinaryTextAreKeptAsWritten(String text) {
        assertThat(PlainText.line(text, MAX)).isEqualTo(text);
        assertThat(PlainText.block(text, MAX)).isEqualTo(text);
    }

    @ParameterizedTest
    @ValueSource(ints = {0x00, 0x01, 0x07, 0x1B, 0x7F, 0x85, 0x9F, 0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x2066,
            0x2067, 0x2068, 0x2069, 0xD800, 0xDFFF})
    void invisibleAndDisguisingCharactersAreRemoved(int character) {
        String text = "a" + Character.toString(character) + "b";

        assertThat(PlainText.line(text, MAX)).isEqualTo("ab");
        assertThat(PlainText.block(text, MAX)).isEqualTo("ab");
    }

    @Test
    void onlyABlockKeepsLineBreaksAndTabs() {
        String text = "one\r\ntwo\tthree\nfour";

        assertThat(PlainText.block(text, MAX)).isEqualTo(text);
        assertThat(PlainText.line(text, MAX)).isEqualTo("onetwothreefour");
        assertThat(PlainText.line("a\u2028b\u2029c", MAX)).isEqualTo("abc");
    }

    @Test
    void theEndsAreTrimmed() {
        assertThat(PlainText.line("  \u2003title \t ", MAX)).isEqualTo("title");
        assertThat(PlainText.block("\n\n text \n", MAX)).isEqualTo("text");
        assertThat(PlainText.line(" \u0000\u202E ", MAX)).isEmpty();
    }

    @Test
    void textIsComposedEvenAroundARemovedCharacter() {
        assertThat(PlainText.line("e\u0301", MAX)).isEqualTo("\u00e9");
        assertThat(PlainText.line("e\u0000\u0301", MAX)).isEqualTo("\u00e9");
    }

    /** As many marks as fill a draft of 4 MiB, in the order that costs NFC the most to sort. */
    @Test
    void textFarOverItsMaximumIsNotNormalized() {
        String text = "a" + "\u0301".repeat(1_000_000) + "\u0316".repeat(1_000_000);

        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            assertThat(PlainText.line(text, 120)).isEqualTo(text);
            assertThat(PlainText.block(text, 2000)).isEqualTo(text);
        });
    }

    @Test
    void decomposedTextThatFitsOnceComposedIsStillComposed() {
        // Alpha with three marks: four units that become one, the most NFC can gather.
        String decomposed = "\u03B1\u0314\u0301\u0345".repeat(MAX);

        assertThat(PlainText.line(decomposed, MAX)).isEqualTo("\u1F85".repeat(MAX));
        assertThat(PlainText.block("e\u0301".repeat(2000), 2000)).isEqualTo("\u00e9".repeat(2000));
    }

    @Test
    void spaceAroundATextDoesNotCountTowardsItsLength() {
        String space = " ".repeat(10 * MAX);

        assertThat(PlainText.line(space + "e\u0301" + space, MAX)).isEqualTo("\u00e9");
    }

    @Test
    void aMissingTextStaysMissing() {
        assertThat(PlainText.line(null, MAX)).isNull();
        assertThat(PlainText.block(null, MAX)).isNull();
    }
}
