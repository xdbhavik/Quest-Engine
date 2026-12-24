package com.questengine.blueprint;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "edges")
class Edge {

    @Id
    private UUID id;
    private UUID versionId;
    private UUID fromNodeKey;
    private UUID toNodeKey;

    protected Edge() {
    }

    UUID fromNodeKey() {
        return fromNodeKey;
    }

    UUID toNodeKey() {
        return toNodeKey;
    }
}
