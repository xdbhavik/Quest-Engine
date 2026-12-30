package com.questengine.blueprint;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The roadmaps that wait for their owner to accept them, which {@link RoadmapRepository} does not find (task 2.6.2). They
 * are named by their only version, as the job that made them knows it. No permission is checked: the caller must already
 * have made sure that the job is the user's.
 */
@Component
public class PreviewRoadmaps {

    public record Shown(UUID roadmapId, String title, VersionView version) {
    }

    private final JdbcClient jdbc;
    private final VersionReader reader;

    PreviewRoadmaps(JdbcClient jdbc, VersionReader reader) {
        this.jdbc = jdbc;
        this.reader = reader;
    }

    /** Empty if there is no such version, or if its roadmap is not a preview any more. */
    public Optional<Shown> read(UUID versionId) {
        return jdbc.sql("SELECT r.id, r.title FROM roadmaps r JOIN roadmap_versions v ON v.roadmap_id = r.id "
                + "WHERE v.id = ? AND r.preview")
                .param(versionId)
                .query((row, n) -> new Shown(row.getObject("id", UUID.class), row.getString("title"),
                        reader.read(versionId)))
                .optional();
    }
}
