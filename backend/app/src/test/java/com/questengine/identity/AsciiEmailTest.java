package com.questengine.identity;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.Email;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AsciiEmailTest {

    private record Ours(@AsciiEmail String email) {
    }

    private record Standard(@Email String email) {
    }

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void start() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void stop() {
        factory.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "ann@example.com", "a.b+c@sub.example.co", "ann@localhost", "\"a b\"@example.com",
            "ann@[192.168.0.1]", "ann", "@example.com", "ann@", "ann@@example.com", "an n@example.com",
            "ann@example..com", "ann@-example.com", ".ann@example.com"})
    void shortAsciiTextIsJudgedAsByTheStandardConstraint(String value) {
        assertThat(validator.validate(new Ours(value)).isEmpty())
                .isEqualTo(validator.validate(new Standard(value)).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ännie@example.com", "ann@exämple.com"})
    void nonAsciiTextIsRefused(String value) {
        assertThat(validator.validate(new Ours(value))).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {255, 100_000})
    void textOver254CharactersIsRefused(int length) {
        String value = "a@" + "b.".repeat(length).substring(0, length - 3) + "c";
        assertThat(value).hasSize(length);
        assertThat(validator.validate(new Ours(value))).hasSize(1);
    }
}
