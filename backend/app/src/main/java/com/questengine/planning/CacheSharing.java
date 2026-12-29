package com.questengine.planning;

import com.questengine.identity.SharingConsent;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A user's choice to share the plans generated for them, and its end (tasks 2.2.6 and 2.2.9). It is off until they turn
 * it on. The user row is locked first, then the entries, so a plan is either shared before a change and removed by it,
 * or not shared at all.
 */
@Service
public class CacheSharing {

    private final SharingConsent consent;
    private final PlanCache cache;
    private final CacheEvents events;

    CacheSharing(SharingConsent consent, PlanCache cache, CacheEvents events) {
        this.consent = consent;
        this.cache = cache;
        this.events = events;
    }

    /** Applies to what is asked for from now on. What was asked for earlier stays private, finished or not. */
    @Transactional
    void optIn(UUID userId) {
        consent.give(userId);
    }

    /**
     * Stops sharing and removes what the user shared. The copies others made stay. Turning sharing on again brings
     * nothing back, and what was reported or withdrawn stays blocked.
     */
    @Transactional
    void optOut(UUID userId) {
        consent.withdraw(userId);
        cache.removeContributions(userId, CacheEvents.Reason.OPTED_OUT);
    }

    /**
     * What deleting an account must call (package 4.7), in the transaction that deletes it. It does what opting out
     * does and removes the user's link from the log. An account whose entries are still there cannot be deleted: the
     * database refuses it.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void forget(UUID userId) {
        consent.withdraw(userId);
        cache.removeContributions(userId, CacheEvents.Reason.ACCOUNT_DELETED);
        events.unlink(userId);
    }
}
