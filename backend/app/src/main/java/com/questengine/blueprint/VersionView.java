package com.questengine.blueprint;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A whole version as sent to the client. Keys are the stable ones that later versions and progress refer to. */
public record VersionView(
        UUID id,
        int versionNo,
        UUID parentVersionId,
        VersionAuthor createdBy,
        Instant createdAt,
        List<NodeView> nodes,
        List<EdgeView> edges) {

    public record NodeView(
            UUID key,
            String title,
            String description,
            int tier,
            int estimatedMinutes,
            boolean requiredGoal,
            Position position,
            int xpValue,
            List<ChecklistView> checklist,
            List<ResourceView> resources) {
    }

    public record ChecklistView(UUID key, String label, int estimatedMinutes) {
    }

    public record ResourceView(
            ResourceKind kind,
            String url,
            String title,
            ResourceCost cost,
            String language,
            ResourceLevel level) {
    }

    public record EdgeView(UUID from, UUID to) {
    }
}
