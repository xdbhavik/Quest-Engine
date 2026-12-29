package com.questengine.planning;

import com.questengine.identity.SharingConsent;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A user's choice to share the plans generated for them (task 2.2.6). It is off until they turn it on. */
@Service
class CacheSharing {

    private final SharingConsent consent;

    CacheSharing(SharingConsent consent) {
        this.consent = consent;
    }

    /** Applies to what is asked for from now on. What was generated earlier, or is being generated now, stays private. */
    @Transactional
    void optIn(UUID userId) {
        consent.give(userId);
    }

    @Transactional
    void optOut(UUID userId) {
        consent.withdraw(userId);
    }
}
