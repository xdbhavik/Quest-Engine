package com.questengine.blueprint;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Immutable
@Table(name = "nodes")
class Node {

    @Id
    private UUID id;
    private UUID versionId;
    private UUID nodeKey;
    private String title;
    private String description;
    private int tier;
    private int estimatedMinutes;
    private int xpValue;
    @Column(name = "is_required_goal")
    private boolean requiredGoal;
    @JdbcTypeCode(SqlTypes.JSON)
    private Position positionHint;

    protected Node() {
    }

    UUID id() {
        return id;
    }

    UUID nodeKey() {
        return nodeKey;
    }

    String title() {
        return title;
    }

    String description() {
        return description;
    }

    int tier() {
        return tier;
    }

    int estimatedMinutes() {
        return estimatedMinutes;
    }

    int xpValue() {
        return xpValue;
    }

    boolean requiredGoal() {
        return requiredGoal;
    }

    Position positionHint() {
        return positionHint;
    }
}
