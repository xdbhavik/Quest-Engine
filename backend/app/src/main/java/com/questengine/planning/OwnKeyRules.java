package com.questengine.planning;

import com.questengine.shared.error.ApiException;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** What a job that the user's own key pays for must meet. */
@Component
class OwnKeyRules {

    private final OwnKeyStore keys;
    private final SupportedModels supported;

    OwnKeyRules(OwnKeyStore keys, SupportedModels supported) {
        this.keys = keys;
        this.supported = supported;
    }

    /** @throws ApiException a 409 {@code OWN_KEY_MISSING} if the user has saved no key for the model's provider */
    void requireSaved(UUID user, String model) {
        if (!keys.has(user, supported.providerOf(model))) {
            throw new ApiException(HttpStatus.CONFLICT, "OWN_KEY_MISSING",
                    "Save a key for this provider first.", Map.of());
        }
    }
}
