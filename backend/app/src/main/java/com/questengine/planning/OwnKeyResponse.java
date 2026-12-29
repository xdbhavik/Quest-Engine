package com.questengine.planning;

import java.time.Instant;

/**
 * All that is ever told about a saved key, not even its last characters.
 *
 * @param checkedAt when the provider accepted it, just before it was saved
 */
record OwnKeyResponse(String provider, Instant checkedAt, OwnKeyStore.Status status) {

    static OwnKeyResponse of(OwnKeyStore.Entry entry) {
        return new OwnKeyResponse(entry.provider().id(), entry.checkedAt(), entry.status());
    }
}
