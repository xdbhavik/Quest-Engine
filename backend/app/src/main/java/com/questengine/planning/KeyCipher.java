package com.questengine.planning;

import com.questengine.shared.config.QuestEngineProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Encrypts users' provider keys with AES-256-GCM. Whose key it is, for which provider and with which secret are part of
 * what is checked, so what was encrypted for one user cannot be decrypted for another.
 *
 * <p>The secrets come from the environment, {@code USER_KEYS_SECRET_V1} and so on, each 32 random bytes in Base64. Like
 * our provider keys they are not settings, whose values can appear in the message when one is not valid.
 */
@Component
class KeyCipher {

    /** @param secretVersion which secret it was encrypted with */
    record Sealed(int secretVersion, byte[] nonce, byte[] ciphertext) {
    }

    /** What is stored is not a key of this user for this provider, or its secret is not here. */
    static final class UnreadableKeyException extends RuntimeException {

        private UnreadableKeyException() {
            super("A stored provider key cannot be decrypted");
        }
    }

    static final int MAX_VERSION = 99;

    private static final String NAME = "USER_KEYS_SECRET_V";
    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int SECRET_BYTES = 32;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final Map<Integer, SecretKey> secrets = new HashMap<>();
    private final int current;
    private final SecureRandom random = new SecureRandom();

    KeyCipher(Environment environment, QuestEngineProperties properties) {
        this.current = properties.ownKeys().secretVersion();
        for (int version = 1; version <= MAX_VERSION; version++) {
            String value = environment.getProperty(NAME + version, "").strip();
            if (!value.isEmpty()) {
                secrets.put(version, secret(version, value));
            }
        }
    }

    private static SecretKey secret(int version, String value) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException ex) {
            // Without the cause, which can repeat part of the secret.
            bytes = new byte[0];
        }
        if (bytes.length != SECRET_BYTES) {
            throw new IllegalStateException(NAME + version + " must hold " + SECRET_BYTES + " bytes in Base64");
        }
        return new SecretKeySpec(bytes, "AES");
    }

    /** False if the secret that new keys would be encrypted with is not here. */
    boolean isReady() {
        return secrets.containsKey(current);
    }

    /** The secret that keys are to be encrypted with from now on. */
    int currentVersion() {
        return current;
    }

    Sealed seal(UUID owner, AiProvider provider, ProviderKey key) {
        if (!isReady()) {
            throw new IllegalStateException("There is no secret to encrypt a provider key with");
        }
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        byte[] plain = key.getValue().getBytes(StandardCharsets.US_ASCII);
        try {
            return new Sealed(current, nonce,
                    cipher(Cipher.ENCRYPT_MODE, owner, provider, current, nonce).doFinal(plain));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("A provider key could not be encrypted");
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    /** @throws UnreadableKeyException if it was not encrypted for this owner and provider, or its secret is missing */
    ProviderKey open(UUID owner, AiProvider provider, Sealed sealed) {
        if (!secrets.containsKey(sealed.secretVersion())) {
            throw new UnreadableKeyException();
        }
        byte[] plain;
        try {
            plain = cipher(Cipher.DECRYPT_MODE, owner, provider, sealed.secretVersion(), sealed.nonce())
                    .doFinal(sealed.ciphertext());
        } catch (GeneralSecurityException ex) {
            throw new UnreadableKeyException();
        }
        try {
            return ProviderKey.of(new String(plain, StandardCharsets.US_ASCII));
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    private Cipher cipher(int mode, UUID owner, AiProvider provider, int version, byte[] nonce)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(ALGORITHM);
        cipher.init(mode, secrets.get(version), new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD((owner + "/" + provider.name() + "/" + version).getBytes(StandardCharsets.US_ASCII));
        return cipher;
    }
}
