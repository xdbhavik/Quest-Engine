package com.questengine.blueprint;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/**
 * A deleted roadmap, and one that is still a preview, is found by no query here, so it looks missing to everyone. A new
 * query must leave out both.
 */
interface RoadmapRepository extends JpaRepository<Roadmap, UUID> {

    @Query("select r from Roadmap r where r.id = :id and r.deletedAt is null and r.preview = false")
    Optional<Roadmap> findLive(UUID id);

    Slice<Roadmap> findByOwnerIdAndDeletedAtIsNullAndPreviewFalse(UUID ownerId, Pageable page);

    /** As {@link #lockLive}, but other sharers may hold the row too. A change to the roadmap waits. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select r from Roadmap r where r.id = :id and r.deletedAt is null and r.preview = false")
    Optional<Roadmap> shareLive(UUID id);

    /** As {@link #shareLive}, and finds previews too. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select r from Roadmap r where r.id = :id and r.deletedAt is null")
    Optional<Roadmap> shareLiveOrPreview(UUID id);

    /**
     * Holds the row until the transaction ends, so changes to one roadmap take turns. Call it before anything else
     * loads the roadmap, so that what is compared is what is locked.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Roadmap r where r.id = :id and r.deletedAt is null and r.preview = false")
    Optional<Roadmap> lockLive(UUID id);
}
