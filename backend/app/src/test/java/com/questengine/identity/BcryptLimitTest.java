package com.questengine.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Why login, and not only registration, refuses more than 72 bytes. */
class BcryptLimitTest {

    private final PasswordEncoder passwords = PasswordEncoderFactories.createDelegatingPasswordEncoder();

    @Test
    void hashingRefusesLongInputButCheckingCutsIt() {
        String longest = "a".repeat(Credentials.MAX_PASSWORD_BYTES);
        String hash = passwords.encode(longest);

        assertThatThrownBy(() -> passwords.encode(longest + "b")).isInstanceOf(IllegalArgumentException.class);
        assertThat(passwords.matches(longest + "b", hash)).isTrue();
    }
}
