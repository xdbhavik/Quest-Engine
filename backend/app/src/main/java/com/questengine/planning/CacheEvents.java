package com.questengine.planning;

import com.questengine.blueprint.RoadmapDeleted;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.event.EventListener;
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

    /** Forgets that a roadmap was a copy when its owner deletes it. The events themselves stay. */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    void unlink(RoadmapDeleted deleted) {
        jdbc.sql("UPDATE cache_events SET roadmap_id = NULL WHERE roadmap_id = ?")
                .param(deleted.roadmapId())
                .update();
    }

    /** Whether this roadmap is a copy that was served, edited since or not. */
    boolean wasServed(UUID roadmapId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM cache_events WHERE roadmap_id = ? AND kind = 'SERVED')")
                .param(roadmapId)
                .query(Boolean.class)
                .single();
    }

    /**
     * Records that the owner of a copy reported it, and returns the entry it was made from. Empty if they had already.
     * The versions come from when it was served, because the entry itself may be gone.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<UUID> recordReport(UUID roadmapId) {
        return jdbc.sql("""
                        INSERT INTO cache_events (entry_id, kind, model, generator_version, validation_version,
                                                  safety_version, roadmap_id)
                        SELECT entry_id, 'REPORTED', model, generator_version, validation_version, safety_version,
                               roadmap_id
                        FROM cache_events WHERE roadmap_id = ? AND kind = 'SERVED'
                        ON CONFLICT ON CONSTRAINT cache_events_once_per_copy DO NOTHING
                        RETURNING entry_id
                        """)
                .param(roadmapId)
                .query(UUID.class)
                .optional();
    }

    /**
     * Records an event with the versions of the entry, which must still exist.
     *
     * @param reason    why, null if the kind says it all
     * @param roadmapId the user's copy that was served, null for the other kinds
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
