package com.questengine.blueprint;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Inserts a version: a graph that has already passed validation. There is no update or delete. Plain JDBC sends each
 * table as one batch. Call it inside the transaction that holds the roadmap lock.
 */
@Component
class VersionWriter {

    private static final int BATCH = 500;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    VersionWriter(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * @param keys   the stored key of each node, by the key the draft used
     * @param parent the version this one was edited from, null for the first
     * @param origin where this version was copied from, null if it was not
     * @return the ID of the new version
     */
    UUID insert(UUID roadmapId, UUID parent, VersionAuthor author, VersionOrigin origin, DraftRequest draft,
            Map<String, UUID> keys) {
        UUID versionId = UUID.randomUUID();
        jdbc.update("INSERT INTO roadmap_versions (id, roadmap_id, version_no, parent_version_id, created_by, "
                + "origin) SELECT ?, ?, coalesce(max(version_no), 0) + 1, ?, ?, ? "
                + "FROM roadmap_versions WHERE roadmap_id = ?",
                versionId, roadmapId, parent, author.name(), origin == null ? null : origin.name(), roadmapId);

        List<NodeRow> nodes = draft.nodes().stream().map(node -> new NodeRow(UUID.randomUUID(), node)).toList();
        jdbc.batchUpdate("INSERT INTO nodes (id, version_id, node_key, title, description, tier, "
                + "estimated_minutes, xp_value, is_required_goal, position_hint) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)",
                nodes, BATCH, (statement, row) -> {
                    DraftRequest.NodeInput node = row.node();
                    set(statement, row.id(), versionId, keys.get(node.key()), node.title(), node.description(),
                            node.tier(), node.estimatedMinutes(), NodeXp.of(node.estimatedMinutes()),
                            node.requiredGoal(), jsonOf(node.position()));
                });
        jdbc.batchUpdate("INSERT INTO edges (version_id, from_node_key, to_node_key) VALUES (?, ?, ?)",
                draft.edges(), BATCH, (statement, edge) ->
                        set(statement, versionId, keys.get(edge.from()), keys.get(edge.to())));
        insertChecklists(nodes);
        insertResources(nodes);
        return versionId;
    }

    private void insertChecklists(List<NodeRow> nodes) {
        List<Object[]> rows = new ArrayList<>();
        for (NodeRow node : nodes) {
            List<DraftRequest.ChecklistInput> items = node.node().checklist();
            for (int i = 0; i < items.size(); i++) {
                DraftRequest.ChecklistInput item = items.get(i);
                UUID key = item.key() == null ? UUID.randomUUID() : UUID.fromString(item.key());
                rows.add(new Object[] {node.id(), key, item.label(), i, item.estimatedMinutes()});
            }
        }
        jdbc.batchUpdate("INSERT INTO node_checklist_items "
                + "(node_id, checklist_key, label, sort_order, estimated_minutes) VALUES (?, ?, ?, ?, ?)",
                rows, BATCH, (statement, row) -> set(statement, row));
    }

    private void insertResources(List<NodeRow> nodes) {
        List<Object[]> rows = new ArrayList<>();
        for (NodeRow node : nodes) {
            List<DraftRequest.ResourceInput> links = node.node().resources();
            for (int i = 0; i < links.size(); i++) {
                DraftRequest.ResourceInput link = links.get(i);
                rows.add(new Object[] {node.id(), link.kind().name(), link.url(), link.title(), link.cost().name(),
                        link.language(), link.level() == null ? null : link.level().name(), i});
            }
        }
        jdbc.batchUpdate("INSERT INTO node_resources "
                + "(node_id, kind, url, title, cost, language, level, sort_order) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                rows, BATCH, (statement, row) -> set(statement, row));
    }

    private static void set(PreparedStatement statement, Object... values) throws SQLException {
        for (int i = 0; i < values.length; i++) {
            statement.setObject(i + 1, values[i]);
        }
    }

    private String jsonOf(Position position) {
        try {
            return position == null ? null : json.writeValueAsString(position);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private record NodeRow(UUID id, DraftRequest.NodeInput node) {
    }
}
