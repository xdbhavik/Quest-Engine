package com.questengine.planning;

import com.questengine.planning.KeyCipher.UnreadableKeyException;
import com.questengine.planning.OwnKeyStore.Stored;
import java.util.List;
import java.util.SortedMap;
import java.util.UUID;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Encrypts users' keys again after a change of secret. To change it: give every instance the new secret, then make it
 * the current one, then wait until every instance has it and this reports that no key needs the old one, and only then
 * take the old one away. It runs again and again, because an instance that has not been restarted yet still uses the old
 * secret. Such an instance leaves newer keys alone, so the version may only go up.
 */
@Component
class OwnKeyRotation {

    private static final Logger log = LoggerFactory.getLogger(OwnKeyRotation.class);
    private static final UUID FIRST = new UUID(0, 0);
    private static final int BATCH = 100;

    private final KeyCipher cipher;
    private final OwnKeyStore store;

    OwnKeyRotation(KeyCipher cipher, OwnKeyStore store) {
        this.cipher = cipher;
        this.store = store;
    }

    @Scheduled(fixedDelayString = "${quest-engine.own-keys.rotate-every}", initialDelayString = "PT1M")
    @SchedulerLock(name = "own-key-rotation", lockAtMostFor = "PT10M")
    public void rotate() {
        if (!cipher.isReady()) {
            return;
        }
        int done = 0;
        int unreadable = 0;
        UUID last = FIRST;
        List<Stored> batch;
        while (!(batch = store.encryptedBefore(cipher.currentVersion(), last, BATCH)).isEmpty()) {
            for (Stored key : batch) {
                last = key.id();
                try {
                    ProviderKey opened = cipher.open(key.owner(), key.provider(), key.sealed());
                    if (store.reseal(key, cipher.seal(key.owner(), key.provider(), opened))) {
                        done++;
                    }
                } catch (UnreadableKeyException ex) {
                    // Left as it is: its secret may come back.
                    unreadable++;
                }
            }
        }
        if (unreadable > 0) {
            log.error("{} users' provider keys cannot be decrypted with any secret that is here", unreadable);
        }
        if (done > 0) {
            log.info("Encrypted {} users' provider keys again, with secret version {}", done, cipher.currentVersion());
        }
        // The first secret has none before it.
        if (cipher.currentVersion() > 1) {
            SortedMap<Integer, Integer> remaining = store.countBefore(cipher.currentVersion());
            remaining.forEach((version, keys) ->
                    log.warn("{} users' provider keys still need secret version {}", keys, version));
            if (remaining.isEmpty()) {
                log.info("No user's provider key needs a secret before version {}", cipher.currentVersion());
            }
        }
    }
}
