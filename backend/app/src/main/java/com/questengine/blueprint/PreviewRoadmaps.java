package com.questengine.blueprint;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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

    /**
     * Makes it an ordinary roadmap of its owner, and holds it until the caller's transaction ends. The caller holds the
     * job and then the owner's row.
     *
     * @return the roadmap's ID
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID release(UUID versionId) {
        return jdbc.sql("UPDATE roadmaps SET preview = false, updated_at = now() "
                + "WHERE latest_version_id = ? AND preview RETURNING id")
                .param(versionId)
                .query(UUID.class)
                .single();
    }

    /**
     * Deletes it with everything in it, for good: nobody has ever started it. If it was a copy of a shared plan, the
     * cache's log keeps the event and loses the link. The caller holds the job, which must no longer name the version.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void delete(UUID versionId) {
        UUID roadmap = jdbc.sql("UPDATE roadmaps SET latest_version_id = NULL WHERE latest_version_id = ? AND preview "
                + "RETURNING id")
                .param(versionId)
                .query(UUID.class)
                .single();
        String nodes = " WHERE node_id IN (SELECT id FROM nodes WHERE version_id = ?)";
        for (String part : List.of("node_checklist_items" + nodes, "node_resources" + nodes,
                "edges WHERE version_id = ?", "nodes WHERE version_id = ?", "roadmap_versions WHERE id = ?")) {
            jdbc.sql("DELETE FROM " + part).param(versionId).update();
        }
        jdbc.sql("DELETE FROM roadmaps WHERE id = ?").param(roadmap).update();
    }
}
