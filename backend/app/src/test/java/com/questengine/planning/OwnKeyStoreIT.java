package com.questengine.planning;

import static com.questengine.planning.OwnKeySecrets.ONE;
import static com.questengine.planning.OwnKeySecrets.TWO;
import static com.questengine.planning.OwnKeySecrets.cipher;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.planning.KeyCipher.Sealed;
import com.questengine.planning.KeyCipher.UnreadableKeyException;
import com.questengine.planning.OwnKeyStore.Stored;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The table of users' keys, and a change of the secret they are encrypted with (task 2.4b.1). */
@SpringBootTest
@Import(PostgresContainer.class)
@ExtendWith(OutputCaptureExtension.class)
class OwnKeyStoreIT {

    @Autowired
    private OwnKeyStore store;
    @Autowired
    private JdbcClient jdbc;
    private UUID ann;
    private UUID bob;

    @BeforeEach
    void accounts() {
        clear();
        ann = Jobs.user(jdbc, "ann");
        bob = Jobs.user(jdbc, "bob");
    }

    @AfterEach
    void clear() {
        Jobs.clear(jdbc);
    }

    @Test
    void aRowCopiedOrMovedToAnotherUserOrProviderCannotBeRead() {
        KeyCipher cipher = cipher(1, ONE);
        save(cipher, ann, AiProvider.GROQ, "key-of-ann");
        jdbc.sql("INSERT INTO user_api_keys (user_id, provider, ciphertext, nonce, secret_version) "
                + "SELECT ?, provider, ciphertext, nonce, secret_version FROM user_api_keys").param(bob).update();
        jdbc.sql("INSERT INTO user_api_keys (user_id, provider, ciphertext, nonce, secret_version) "
                + "SELECT user_id, 'OPENAI', ciphertext, nonce, secret_version FROM user_api_keys WHERE user_id = ?")
                .param(ann).update();

        assertThat(read(cipher, ann, AiProvider.GROQ)).isEqualTo("key-of-ann");
        assertThatThrownBy(() -> read(cipher, bob, AiProvider.GROQ)).isInstanceOf(UnreadableKeyException.class);
        assertThatThrownBy(() -> read(cipher, ann, AiProvider.OPENAI)).isInstanceOf(UnreadableKeyException.class);
    }

    @Test
    void aUserHasOneKeyForEachProviderAndANewOneReplacesIt() {
        KeyCipher cipher = cipher(1, ONE);
        save(cipher, ann, AiProvider.GROQ, "old");
        save(cipher, ann, AiProvider.OPENAI, "other");
        save(cipher, bob, AiProvider.GROQ, "key-of-bob");
        jdbc.sql("UPDATE user_api_keys SET status = 'REFUSED'").update();

        save(cipher, ann, AiProvider.GROQ, "new");

        assertThat(store.list(ann)).extracting(entry -> entry.provider() + " " + entry.status())
                .containsExactly("GROQ ACTIVE", "OPENAI REFUSED");
        assertThat(read(cipher, ann, AiProvider.GROQ)).isEqualTo("new");
        assertThat(read(cipher, bob, AiProvider.GROQ)).isEqualTo("key-of-bob");

        store.remove(ann, AiProvider.GROQ);
        store.remove(ann, AiProvider.GEMINI);
        assertThat(store.list(ann)).extracting(OwnKeyStore.Entry::provider).containsExactly(AiProvider.OPENAI);
        assertThat(store.list(bob)).hasSize(1);

        // Deleting the account deletes its keys.
        jdbc.sql("DELETE FROM users WHERE id = ?").param(ann).update();
        assertThat(store.list(ann)).isEmpty();
        assertThat(store.changes(ann, AiProvider.GROQ)).isZero();
        assertThat(store.changes(bob, AiProvider.GROQ)).isOne();
    }

    @Test
    void aKeyIsSavedOnlyIfNothingChangedSinceItWasLookedAt() {
        KeyCipher cipher = cipher(1, ONE);
        Sealed key = cipher.seal(ann, AiProvider.GROQ, ProviderKey.of("key"));
        assertThat(store.save(ann, AiProvider.GROQ, key, 0)).isPresent();
        assertThat(store.save(ann, AiProvider.GROQ, key, 0)).isEmpty();
        store.remove(ann, AiProvider.GROQ);
        // As there is no key now, only the count can tell.
        assertThat(store.save(ann, AiProvider.GROQ, key, 0)).isEmpty();
        assertThat(store.save(ann, AiProvider.GROQ, key, 1)).isEmpty();
        assertThat(store.list(ann)).isEmpty();
        assertThat(store.save(ann, AiProvider.GROQ, key, 2)).isPresent();

        // A change of secret is no change by the user.
        KeyCipher during = cipher(2, ONE, TWO);
        new OwnKeyRotation(during, store).rotate();
        assertThat(store.changes(ann, AiProvider.GROQ)).isEqualTo(3);
    }

    @Test
    void aChangeOfSecretLosesNoKeyAndEndsWithTheOldOneUnused() {
        KeyCipher before = cipher(1, ONE);
        // More than one batch.
        for (int i = 0; i < 101; i++) {
            save(before, Jobs.user(jdbc, "user" + i), AiProvider.GROQ, "key-" + i);
        }
        save(before, ann, AiProvider.GROQ, "key-of-ann");

        // An instance with both still reads the old ones, and a key saved now uses the new secret.
        KeyCipher during = cipher(2, ONE, TWO);
        save(during, bob, AiProvider.GROQ, "key-of-bob");
        assertThat(read(during, ann, AiProvider.GROQ)).isEqualTo("key-of-ann");
        new OwnKeyRotation(during, store).rotate();
        // One that has not been restarted saves another with the old secret, which the next run finds.
        save(before, ann, AiProvider.OPENAI, "late");
        new OwnKeyRotation(during, store).rotate();
        new OwnKeyRotation(during, store).rotate();

        KeyCipher after = cipher(2, null, TWO);
        assertThat(all()).hasSize(104);
        assertThat(all()).allSatisfy(key -> assertThat(open(after, key)).isNotBlank());
        assertThat(read(after, ann, AiProvider.GROQ)).isEqualTo("key-of-ann");
        assertThat(read(after, ann, AiProvider.OPENAI)).isEqualTo("late");
        assertThat(read(after, bob, AiProvider.GROQ)).isEqualTo("key-of-bob");
    }

    @Test
    void aKeyReplacedOrRemovedDuringTheChangeStaysSo() {
        KeyCipher before = cipher(1, ONE);
        KeyCipher during = cipher(2, ONE, TWO);
        save(before, ann, AiProvider.GROQ, "old");
        save(before, bob, AiProvider.GROQ, "gone");
        List<Stored> read = store.encryptedBefore(2, new UUID(0, 0), 10);
        save(before, ann, AiProvider.GROQ, "new");
        store.remove(bob, AiProvider.GROQ);

        for (Stored key : read) {
            assertThat(store.reseal(key, during.seal(key.owner(), key.provider(), ProviderKey.of("old")))).isFalse();
        }

        assertThat(read(before, ann, AiProvider.GROQ)).isEqualTo("new");
        assertThat(store.list(bob)).isEmpty();
    }

    @Test
    void aKeyThatCannotBeReadIsReportedAndKeptAndHoldsUpNoOther(CapturedOutput output) {
        KeyCipher during = cipher(2, ONE, TWO);
        save(cipher(1, TWO), ann, AiProvider.GROQ, "of-a-lost-secret");
        save(cipher(1, ONE), ann, AiProvider.OPENAI, "fine");
        save(cipher(1, ONE), bob, AiProvider.OPENAI, "fine");

        new OwnKeyRotation(during, store).rotate();

        assertThat(jdbc.sql("SELECT count(*) FROM user_api_keys WHERE secret_version = 1").query(Integer.class)
                .single()).isOne();
        assertThat(read(cipher(1, TWO), ann, AiProvider.GROQ)).isEqualTo("of-a-lost-secret");
        assertThat(output.getAll()).contains("1 users' provider keys cannot be decrypted")
                .contains("Encrypted 2 users' provider keys again").doesNotContain("of-a-lost-secret")
                .contains("1 users' provider keys still need secret version 1")
                .doesNotContain("No user's provider key");

        store.remove(ann, AiProvider.GROQ);
        new OwnKeyRotation(during, store).rotate();
        assertThat(output.getAll()).contains("No user's provider key needs a secret before version 2");
    }

    @Test
    void anInstanceThatStillUsesTheOldSecretLeavesNewerKeysAlone(CapturedOutput output) {
        save(cipher(2, ONE, TWO), ann, AiProvider.GROQ, "new");

        new OwnKeyRotation(cipher(1, ONE, TWO), store).rotate();

        assertThat(read(cipher(2, null, TWO), ann, AiProvider.GROQ)).isEqualTo("new");
        assertThat(output.getAll()).doesNotContain("Encrypted 1 users'", "still need", "No user's provider key");
    }

    @Test
    void withoutTheNewSecretNothingIsTouched() {
        save(cipher(1, ONE), ann, AiProvider.GROQ, "key");

        new OwnKeyRotation(cipher(2, ONE), store).rotate();

        assertThat(read(cipher(1, ONE), ann, AiProvider.GROQ)).isEqualTo("key");
    }

    @Test
    void theTableRefusesWhatCannotBeAKey() {
        save(cipher(1, ONE), ann, AiProvider.GROQ, "key");
        refused("user_api_keys_provider_known", "provider = 'OTHER'");
        refused("user_api_keys_status_known", "status = 'OTHER'");
        refused("user_api_keys_nonce_length", "nonce = '\\x00'");
        refused("user_api_keys_ciphertext_length", "ciphertext = nonce");
        refused("user_api_keys_secret_version_positive", "secret_version = 0");
        refused("user_api_keys_user_fk", "user_id = gen_random_uuid()");
    }

    private void refused(String constraint, String change) {
        assertThatThrownBy(() -> jdbc.sql("UPDATE user_api_keys SET " + change).update())
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining(constraint);
    }

    private void save(KeyCipher cipher, UUID user, AiProvider provider, String key) {
        store.save(user, provider, cipher.seal(user, provider, ProviderKey.of(key)), store.changes(user, provider))
                .orElseThrow();
    }

    private String read(KeyCipher cipher, UUID user, AiProvider provider) {
        return open(cipher, all().stream()
                .filter(key -> key.owner().equals(user) && key.provider() == provider).findFirst().orElseThrow());
    }

    private static String open(KeyCipher cipher, Stored key) {
        return cipher.open(key.owner(), key.provider(), key.sealed()).getValue();
    }

    private List<Stored> all() {
        return store.encryptedBefore(Integer.MAX_VALUE, new UUID(0, 0), 1000);
    }
}
