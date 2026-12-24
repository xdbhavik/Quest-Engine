package com.questengine.blueprint;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "node_resources")
class Resource {

    @Id
    private UUID id;
    private UUID nodeId;
    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private ResourceKind kind;
    private String url;
    private String title;
    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private ResourceCost cost;
    private String language;
    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private ResourceLevel level;
    private int sortOrder;

    protected Resource() {
    }

    UUID nodeId() {
        return nodeId;
    }

    ResourceKind kind() {
        return kind;
    }

    String url() {
        return url;
    }

    String title() {
        return title;
    }

    ResourceCost cost() {
        return cost;
    }

    String language() {
        return language;
    }

    ResourceLevel level() {
        return level;
    }
}
