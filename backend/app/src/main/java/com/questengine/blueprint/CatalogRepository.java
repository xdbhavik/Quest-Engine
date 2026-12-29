package com.questengine.blueprint;

import java.sql.Array;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reads the catalog. Only active entries are listed; {@link TemplatePublisher} writes them. */
@Component
class CatalogRepository {

    // One statement, so an entry's names, version and totals are all of the same moment.
    private static final String ACTIVE = """
            SELECT e.goal,
                   ARRAY(SELECT a.name FROM catalog_names a WHERE a.entry_id = e.id AND a.name <> e.goal
                         ORDER BY a.name) AS aliases,
                   e.roadmap_id, r.title, r.goal_text, v.version_no,
                   count(n.id) AS node_count, coalesce(sum(n.estimated_minutes), 0) AS estimated_minutes
            FROM catalog_entries e
            JOIN roadmaps r ON r.id = e.roadmap_id AND r.deleted_at IS NULL
            JOIN roadmap_versions v ON v.id = r.latest_version_id
            LEFT JOIN nodes n ON n.version_id = v.id
            WHERE e.active
              AND (CAST(:key AS varchar) IS NULL
                   OR EXISTS (SELECT 1 FROM catalog_names m WHERE m.entry_id = e.id AND m.name_key = :key))
            GROUP BY e.id, r.id, v.id
            ORDER BY lower(e.goal), e.template_key
            """;

    private final JdbcClient jdbc;

    CatalogRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<CatalogEntry> active() {
        return active(null);
    }

    /** The active entry with this name, which is one at most: names are unique over the whole catalog. */
    Optional<CatalogEntry> activeNamed(String nameKey) {
        return active(Objects.requireNonNull(nameKey)).stream().findFirst();
    }

    private List<CatalogEntry> active(String nameKey) {
        return jdbc.sql(ACTIVE)
                .param("key", nameKey, Types.VARCHAR)
                .query((row, n) -> new CatalogEntry(row.getString("goal"), names(row.getArray("aliases")),
                        row.getObject("roadmap_id", UUID.class), row.getString("title"), row.getString("goal_text"),
                        row.getInt("version_no"), row.getInt("node_count"), row.getLong("estimated_minutes")))
                .list();
    }

    /** Whether every signed-in user may read this roadmap because the catalog lists it. */
    boolean isListed(UUID roadmapId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM catalog_entries WHERE roadmap_id = ? AND active)")
                .param(roadmapId)
                .query(Boolean.class)
                .single();
    }

    private static List<String> names(Array array) throws SQLException {
        return List.of((String[]) array.getArray());
    }
}
