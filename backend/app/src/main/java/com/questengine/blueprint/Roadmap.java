package com.questengine.blueprint;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.UpdateTimestamp;

/** A goal plan and its metadata. The graph is in its versions. */
@Entity
@DynamicUpdate
@Table(name = "roadmaps")
class Roadmap {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID ownerId;
    private String title;
    private String goalText;
    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private Visibility visibility;
    private UUID latestVersionId;
    private Instant deletedAt;
    private boolean preview;
    @CreationTimestamp
    private Instant createdAt;
    @UpdateTimestamp
    private Instant updatedAt;

    protected Roadmap() {
    }

    Roadmap(UUID ownerId, String title, String goalText) {
        this.ownerId = ownerId;
        this.title = title;
        this.goalText = goalText;
        this.visibility = Visibility.PRIVATE;
    }

    /** A plan that its owner has not accepted yet, so no roadmap endpoint shows it, not even to them. */
    static Roadmap hidden(UUID ownerId, String title) {
        Roadmap roadmap = new Roadmap(ownerId, title, null);
        roadmap.preview = true;
        return roadmap;
    }

    /** A catalog roadmap: owned by the system account and readable by every signed-in user while its entry is listed. */
    static Roadmap curated(UUID systemAccount, String title, String summary) {
        Roadmap roadmap = new Roadmap(systemAccount, title, summary);
        roadmap.visibility = Visibility.PUBLIC;
        return roadmap;
    }

    UUID id() {
        return id;
    }

    UUID ownerId() {
        return ownerId;
    }

    String title() {
        return title;
    }

    String goalText() {
        return goalText;
    }

    Visibility visibility() {
        return visibility;
    }

    UUID latestVersionId() {
        return latestVersionId;
    }

    Instant createdAt() {
        return createdAt;
    }

    Instant updatedAt() {
        return updatedAt;
    }

    void rename(String title) {
        this.title = title;
    }

    void changeGoal(String goalText) {
        this.goalText = goalText;
    }

    void advanceTo(UUID versionId) {
        this.latestVersionId = versionId;
    }

    void delete(Instant when) {
        this.deletedAt = when;
    }
}
