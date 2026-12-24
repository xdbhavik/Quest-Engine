package com.questengine.blueprint;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HttpUrlTest {

    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();

    private record Link(@HttpUrl String url) {
    }

    @AfterAll
    static void close() {
        FACTORY.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://example.com",
            "https://example.com/a/b?c=d&e=%20#f",
            "HTTPS://Example.COM",
            "HtTp://example.com:8080/",
            "https://docs.some_site.example.com/x",
            "http://127.0.0.1:80/",
            "http://[::1]:8080/a",
    })
    void webAddressesAreAccepted(String url) {
        assertThat(valid(url)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(1)",
            "JavaScript:alert(1)",
            "JAVASCRIPT://example.com/%0Aalert(1)",
            " javascript:alert(1)",
            "\tjavascript:alert(1)",
            "java\nscript:alert(1)",
            "data:text/html,<script>alert(1)</script>",
            "DATA:text/html;base64,PHNjcmlwdD4=",
            "vbscript:msgbox(1)",
            "file:///etc/passwd",
            "ftp://example.com",
            "//example.com/a",
            "/relative",
            "example.com",
            "http:example.com",
            "http://",
            "http:///path",
            "http://:80/",
            "http://./",
            " https://example.com",
            "https://example.com ",
            "https://exa mple.com",
            "https://example.com/a\u0000b",
            "https://example.com\\@evil.example",
            "https://user@example.com",
            "https://user:secret@example.com",
            "https://@example.com",
            "https://exämple.com",
            "https://example.com/\u202Egpj.exe",
            "",
    })
    void anythingElseIsRefused(String url) {
        assertThat(valid(url)).isFalse();
    }

    @Test
    void theLengthIsLimited() {
        String start = "https://example.com/";

        assertThat(valid(start + "a".repeat(1000 - start.length()))).isTrue();
        assertThat(valid(start + "a".repeat(1001 - start.length()))).isFalse();
    }

    @Test
    void aMissingAddressIsLeftToOtherRules() {
        assertThat(valid(null)).isTrue();
    }

    private static boolean valid(String url) {
        return FACTORY.getValidator().validate(new Link(url)).isEmpty();
    }
}
