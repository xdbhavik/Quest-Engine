package com.questengine.blueprint;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PlainTextTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "<script>alert(1)</script>",
            "<img src=x onerror=alert(1)>",
            "Learn vector<int> & \"maps\"",
            "&lt;b&gt;",
            "नमस्ते 🎯",
    })
    void markupAndOrdinaryTextAreKeptAsWritten(String text) {
        assertThat(PlainText.line(text)).isEqualTo(text);
        assertThat(PlainText.block(text)).isEqualTo(text);
    }

    @ParameterizedTest
    @ValueSource(ints = {0x00, 0x01, 0x07, 0x1B, 0x7F, 0x85, 0x9F, 0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x2066,
            0x2067, 0x2068, 0x2069, 0xD800, 0xDFFF})
    void invisibleAndDisguisingCharactersAreRemoved(int character) {
        String text = "a" + Character.toString(character) + "b";

        assertThat(PlainText.line(text)).isEqualTo("ab");
        assertThat(PlainText.block(text)).isEqualTo("ab");
    }

    @Test
    void onlyABlockKeepsLineBreaksAndTabs() {
        String text = "one\r\ntwo\tthree\nfour";

        assertThat(PlainText.block(text)).isEqualTo(text);
        assertThat(PlainText.line(text)).isEqualTo("onetwothreefour");
        assertThat(PlainText.line("a\u2028b\u2029c")).isEqualTo("abc");
    }

    @Test
    void theEndsAreTrimmed() {
        assertThat(PlainText.line("  \u2003title \t ")).isEqualTo("title");
        assertThat(PlainText.block("\n\n text \n")).isEqualTo("text");
        assertThat(PlainText.line(" \u0000\u202E ")).isEmpty();
    }

    @Test
    void textIsComposedEvenAroundARemovedCharacter() {
        assertThat(PlainText.line("e\u0301")).isEqualTo("\u00e9");
        assertThat(PlainText.line("e\u0000\u0301")).isEqualTo("\u00e9");
    }

    @Test
    void aMissingTextStaysMissing() {
        assertThat(PlainText.line(null)).isNull();
        assertThat(PlainText.block(null)).isNull();
    }
}
