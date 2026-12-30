package com.questengine.planning;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.OwnKeys;
import java.time.Duration;
import java.util.List;
import org.springframework.mock.env.MockEnvironment;

/** Made-up secrets for encrypting users' keys. */
final class OwnKeySecrets {

    /** 32 bytes that nobody should ever use. */
    static final String ONE = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=";
    static final String TWO = "//79/Pv6+fj39vX08/Lx8O/u7ezr6uno5+bl5OPi4eA=";
    /** For the settings of a test. */
    static final String ONE_IS_SET = "USER_KEYS_SECRET_V1=" + ONE;
    static final String TWO_IS_SET = "USER_KEYS_SECRET_V2=" + TWO;

    private OwnKeySecrets() {
    }

    /** What an instance has that was given these secrets, numbered from 1, null for one it does not have. */
    static KeyCipher cipher(int current, String... secrets) {
        MockEnvironment environment = new MockEnvironment();
        for (int i = 0; i < secrets.length; i++) {
            if (secrets[i] != null) {
                environment.setProperty("USER_KEYS_SECRET_V" + (i + 1), secrets[i]);
            }
        }
        return new KeyCipher(environment, new QuestEngineProperties(null, null, null, null, null, null, null, null,
                null, null, new OwnKeys(List.of(), current, Duration.ofHours(1), 1, 10), null, null));
    }
}
