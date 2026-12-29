package com.questengine.planning;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The log of the shared cache (task 2.2.12). An event takes only codes and IDs, so no text of a user can reach it, and
 * it is written in the transaction of what it records, so there is one exactly when that happened.
 */
@Component
class CacheEvents {

    enum Kind {
        SHARED, SERVED, REPORTED, RESTORED, WITHDRAWN
    }

    enum Reason {
        OPTED_OUT, ACCOUNT_DELETED, OPERATOR
    }

    private final JdbcClient jdbc;

    CacheEvents(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Forgets which copies were a user's, before their account is deleted. The events themselves stay. */
    @Transactional(propagation = Propagation.MANDATORY)
    void unlink(UUID userId) {
        jdbc.sql("UPDATE cache_events SET roadmap_id = NULL "
                + "WHERE roadmap_id IN (SELECT id FROM roadmaps WHERE owner_id = ?)")
                .param(userId)
                .update();
    }

    /**
     * Records an event with the versions of the entry, which must still exist.
     *
     * @param reason    why, null if the kind says it all
     * @param roadmapId the user's copy that was served or reported, null for the other kinds
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void record(UUID entryId, Kind kind, Reason reason, UUID roadmapId) {
        int written = jdbc.sql("""
                        INSERT INTO cache_events (entry_id, kind, reason, model, generator_version, validation_version,
                                                  safety_version, roadmap_id)
                        SELECT id, :kind, CAST(:reason AS varchar), model, generator_version, validation_version,
                               safety_version, CAST(:roadmap AS uuid)
                        FROM plan_cache WHERE id = :entry
                        """)
                .param("kind", kind.name())
                .param("reason", reason == null ? null : reason.name())
                .param("roadmap", roadmapId)
                .param("entry", entryId)
                .update();
        if (written != 1) {
            throw new IllegalStateException("There is no cache entry " + entryId);
        }
    }
}
