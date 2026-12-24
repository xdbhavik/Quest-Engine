package com.questengine.blueprint;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "node_checklist_items")
class ChecklistItem {

    @Id
    private UUID id;
    private UUID nodeId;
    private UUID checklistKey;
    private String label;
    private int sortOrder;
    private int estimatedMinutes;

    protected ChecklistItem() {
    }

    UUID nodeId() {
        return nodeId;
    }

    UUID checklistKey() {
        return checklistKey;
    }

    String label() {
        return label;
    }

    int estimatedMinutes() {
        return estimatedMinutes;
    }
}
