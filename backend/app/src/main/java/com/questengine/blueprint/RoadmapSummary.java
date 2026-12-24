package com.questengine.blueprint;

import java.time.Instant;
import java.util.UUID;

/** A roadmap without its graph. The version fields are null before the first save. */
record RoadmapSummary(
        UUID id,
        String title,
        String goalText,
        Visibility visibility,
        UUID latestVersionId,
        Integer latestVersionNo,
        Instant createdAt,
        Instant updatedAt) {

    static RoadmapSummary of(Roadmap roadmap, Integer latestVersionNo) {
        return new RoadmapSummary(roadmap.id(), roadmap.title(), roadmap.goalText(), roadmap.visibility(),
                roadmap.latestVersionId(), latestVersionNo, roadmap.createdAt(), roadmap.updatedAt());
    }
}
