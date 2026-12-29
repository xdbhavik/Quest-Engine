package com.questengine.planning;

import com.questengine.planning.OwnKeyStore.Entry;
import com.questengine.shared.error.ApiException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** The provider keys that a user has saved for themselves (task 2.4b.2). None is ever given back. */
@Service
class OwnKeys {

    private final OwnKeyStore store;
    private final KeyCipher cipher;
    private final ProviderKeyCheck check;
    private final ModelChoices choices;

    OwnKeys(OwnKeyStore store, KeyCipher cipher, ProviderKeyCheck check, ModelChoices choices) {
        this.store = store;
        this.cipher = cipher;
        this.check = check;
        this.choices = choices;
    }

    /** Also while the feature is off, so that a user always sees what is stored. */
    List<Entry> list(UUID user) {
        return store.list(user);
    }

    /** @throws ApiException a 503 {@code OWN_KEYS_UNAVAILABLE} if no key for this provider may be saved */
    void requireAvailable(AiProvider provider) {
        if (!choices.allowsOwn(provider)) {
            throw unavailable();
        }
    }

    static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "OWN_KEYS_UNAVAILABLE",
                "Your own key cannot be used with this provider at the moment.", Map.of());
    }

    /**
     * Saves a key once its provider has accepted it, in place of an earlier one. Otherwise nothing changes. Call it
     * outside a transaction, as the provider can take its time. If the user saves or removes a key for this provider in
     * that time, that stands.
     *
     * @throws ApiException a 400 {@code AI_KEY_REFUSED}, a 409 {@code AI_KEY_CHANGED}, or a 503 {@code AI_KEY_NOT_CHECKED} or
     *     {@code OWN_KEYS_UNAVAILABLE}
     */
    Entry save(UUID user, AiProvider provider, ProviderKey key) {
        requireAvailable(provider);
        long seen = store.changes(user, provider);
        return switch (check.check(provider, key)) {
            case ACCEPTED -> store.save(user, provider, cipher.seal(user, provider, key), seen)
                    .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "AI_KEY_CHANGED",
                            "Your key for this provider was changed or removed meanwhile. This one was not saved.",
                            Map.of()));
            case REFUSED -> throw new ApiException(HttpStatus.BAD_REQUEST, "AI_KEY_REFUSED",
                    "The provider did not accept this key. It was not saved.", Map.of());
            case UNKNOWN -> throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_KEY_NOT_CHECKED",
                    "The key could not be checked with the provider. It was not saved. Try again later.", Map.of());
        };
    }

    /** Also while the feature is off. A call that was already sent is not broken off. */
    void remove(UUID user, AiProvider provider) {
        store.remove(user, provider);
    }
}
