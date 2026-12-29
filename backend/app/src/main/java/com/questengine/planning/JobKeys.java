package com.questengine.planning;

import com.questengine.planning.KeyCipher.UnreadableKeyException;
import com.questengine.planning.OwnKeyStore.Stored;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Finds the key that pays for a job (task 2.4b.3). The job as it is stored decides whose it is, never the request, and
 * one kind never stands in for the other.
 */
@Component
class JobKeys {

    sealed interface Found {
    }

    /** For one call, and not kept after it. */
    record Usable(ProviderKey key) implements Found {
    }

    /** @param code what the job fails with */
    record Missing(String code) implements Found {
    }

    private static final Logger log = LoggerFactory.getLogger(JobKeys.class);

    private final ProviderKeys ours;
    private final OwnKeyStore own;
    private final KeyCipher cipher;
    private final ModelChoices choices;

    JobKeys(ProviderKeys ours, OwnKeyStore own, KeyCipher cipher, ModelChoices choices) {
        this.ours = ours;
        this.own = own;
        this.cipher = cipher;
        this.choices = choices;
    }

    /** The key for one call for a job that a worker holds. Ask again just before each call: the user may change it. */
    Found forJob(Job job, AiProvider provider) {
        return switch (job.keySource()) {
            case OURS -> ours.ours(provider).<Found>map(Usable::new).orElseGet(() -> new Missing("MODEL_KEY_MISSING"));
            case OWN -> own(job, provider);
        };
    }

    private Found own(Job job, AiProvider provider) {
        if (!choices.allowsOwn(provider)) {
            // Switched off since the job was made.
            return new Missing("OWN_KEYS_UNAVAILABLE");
        }
        Stored stored = own.findForJob(job.id(), job.leaseOwner(), provider).orElse(null);
        if (stored == null) {
            return new Missing("OWN_KEY_MISSING");
        }
        try {
            // The owner is checked again here: a key that was not encrypted for this user cannot be read.
            return new Usable(cipher.open(stored.owner(), provider, stored.sealed()));
        } catch (UnreadableKeyException ex) {
            log.error("The stored key for job {} cannot be decrypted", job.id());
            return new Missing("OWN_KEY_UNREADABLE");
        }
    }
}
