package com.questengine.blueprint;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** One snapshot of a graph. Versions, and everything in them, are inserted once and only ever read after that. */
@Entity
@Immutable
@Table(name = "roadmap_versions")
class RoadmapVersion {

    @Id
    private UUID id;
    private UUID roadmapId;
    private int versionNo;
    private UUID parentVersionId;
    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private VersionAuthor createdBy;
    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private VersionOrigin origin;
    private Instant createdAt;

    protected RoadmapVersion() {
    }

    UUID id() {
        return id;
    }

    int versionNo() {
        return versionNo;
    }

    UUID parentVersionId() {
        return parentVersionId;
    }

    VersionAuthor createdBy() {
        return createdBy;
    }

    /** Null unless this version is an unchanged copy. */
    VersionOrigin origin() {
        return origin;
    }

    Instant createdAt() {
        return createdAt;
    }
}
