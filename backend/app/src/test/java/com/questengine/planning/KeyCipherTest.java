package com.questengine.planning;

import static com.questengine.planning.OwnKeySecrets.ONE;
import static com.questengine.planning.OwnKeySecrets.TWO;
import static com.questengine.planning.OwnKeySecrets.cipher;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.planning.KeyCipher.Sealed;
import com.questengine.planning.KeyCipher.UnreadableKeyException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Encrypting users' keys (task 2.4b.1). */
class KeyCipherTest {

    private static final UUID ANN = UUID.randomUUID();
    private static final ProviderKey KEY = ProviderKey.of("made-up-marker-key");

    private final KeyCipher cipher = cipher(1, ONE);

    @Test
    void aKeyComesBackForItsOwnerAndProviderOnly() {
        Sealed sealed = cipher.seal(ANN, AiProvider.GROQ, KEY);

        assertThat(cipher.open(ANN, AiProvider.GROQ, sealed).getValue()).isEqualTo(KEY.getValue());
        assertUnreadable(cipher, UUID.randomUUID(), AiProvider.GROQ, sealed);
        assertUnreadable(cipher, ANN, AiProvider.OPENAI, sealed);
    }

    @Test
    void whatIsStoredDoesNotShowTheKeyAndIsNeverTheSameTwice() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            Sealed sealed = cipher.seal(ANN, AiProvider.GROQ, KEY);
            assertThat(new String(sealed.ciphertext(), StandardCharsets.ISO_8859_1)).doesNotContain("marker");
            assertThat(seen.add(HexFormat.of().formatHex(sealed.nonce()))).as("a nonce is used once").isTrue();
        }
    }

    @Test
    void anyChangedByteIsNoticed() {
        Sealed sealed = cipher.seal(ANN, AiProvider.GROQ, KEY);
        for (int i = 0; i < sealed.ciphertext().length; i++) {
            byte[] changed = sealed.ciphertext().clone();
            changed[i] ^= 1;
            assertUnreadable(cipher, ANN, AiProvider.GROQ, new Sealed(1, sealed.nonce(), changed));
        }
        byte[] nonce = sealed.nonce().clone();
        nonce[0] ^= 1;
        assertUnreadable(cipher, ANN, AiProvider.GROQ, new Sealed(1, nonce, sealed.ciphertext()));
    }

    @Test
    void anotherSecretOrAMissingOneCannotReadIt() {
        Sealed sealed = cipher.seal(ANN, AiProvider.GROQ, KEY);

        assertUnreadable(cipher(1, TWO), ANN, AiProvider.GROQ, sealed);
        assertUnreadable(cipher(2, null, TWO), ANN, AiProvider.GROQ, sealed);
        // The same secret under another number: the number is checked too.
        assertUnreadable(cipher(1, ONE, ONE), ANN, AiProvider.GROQ, new Sealed(2, sealed.nonce(),
                sealed.ciphertext()));
        assertThat(cipher(2, ONE, TWO).open(ANN, AiProvider.GROQ, sealed).getValue()).isEqualTo(KEY.getValue());
    }

    @Test
    void withoutTheCurrentSecretNothingIsEncrypted() {
        for (KeyCipher none : new KeyCipher[] {cipher(1), cipher(1, " "), cipher(2, ONE)}) {
            assertThat(none.isReady()).isFalse();
            assertThatThrownBy(() -> none.seal(ANN, AiProvider.GROQ, KEY)).isInstanceOf(IllegalStateException.class);
        }
        assertThat(cipher.isReady()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"marker not base64", "bWFya2Vy", "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8g"})
    void aBrokenSecretStopsStartupWithoutBeingShown(String secret) {
        assertThatThrownBy(() -> cipher(1, secret)).isInstanceOf(IllegalStateException.class).hasNoCause()
                .hasMessageContaining("USER_KEYS_SECRET_V1")
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(secret));
    }

    private static void assertUnreadable(KeyCipher cipher, UUID owner, AiProvider provider, Sealed sealed) {
        assertThatThrownBy(() -> cipher.open(owner, provider, sealed)).isInstanceOf(UnreadableKeyException.class)
                .hasNoCause();
    }
}
