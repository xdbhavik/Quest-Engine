package com.questengine.progress;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The progress of an enrollment as it changes. It checks no permission and takes no lock: callers hold the enrollment's
 * row.
 */
@Component
class ProgressRepository {

    private final JdbcClient jdbc;

    ProgressRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Every node that is not credited. */
    Map<UUID, Transitions.Progress> nodes(UUID enrollmentId) {
        return jdbc.sql("SELECT node_key, state, prerequisite_reopened FROM node_progress WHERE enrollment_id = ?")
                .param(enrollmentId)
                .query((row, n) -> Map.entry(row.getObject("node_key", UUID.class),
                        new Transitions.Progress(NodeState.valueOf(row.getString("state")),
                                row.getBoolean("prerequisite_reopened"))))
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    void start(UUID enrollmentId, UUID nodeKey) {
        jdbc.sql("UPDATE node_progress SET state = 'IN_PROGRESS', started_at = now(), updated_at = now() "
                + "WHERE enrollment_id = ? AND node_key = ?")
                .params(enrollmentId, nodeKey)
                .update();
    }

    /** An abandoned node was not started. Its checklist is left as it is. */
    void abandon(UUID enrollmentId, UUID nodeKey, NodeState state) {
        jdbc.sql("UPDATE node_progress SET state = ?, started_at = NULL, prerequisite_reopened = false, "
                + "updated_at = now() WHERE enrollment_id = ? AND node_key = ?")
                .params(state.name(), enrollmentId, nodeKey)
                .update();
    }

    /**
     * Completes a node and returns whether this is the first time, which the date it was counted on records. That date
     * is never changed or cleared, so a node completed again is not counted again.
     */
    boolean complete(UUID enrollmentId, UUID nodeKey, LocalDate today) {
        int first = jdbc.sql("UPDATE node_progress SET counted_on = ? "
                + "WHERE enrollment_id = ? AND node_key = ? AND counted_on IS NULL")
                .params(today, enrollmentId, nodeKey)
                .update();
        jdbc.sql("UPDATE node_progress SET state = 'COMPLETED', completed_at = now(), updated_at = now() "
                + "WHERE enrollment_id = ? AND node_key = ?")
                .params(enrollmentId, nodeKey)
                .update();
        return first == 1;
    }

    /** A reopened node was neither started nor completed. The date it was counted on stays. */
    void reopen(UUID enrollmentId, UUID nodeKey, NodeState state) {
        jdbc.sql("UPDATE node_progress SET state = ?, started_at = NULL, completed_at = NULL, "
                + "prerequisite_reopened = false, updated_at = now() WHERE enrollment_id = ? AND node_key = ?")
                .params(state.name(), enrollmentId, nodeKey)
                .update();
    }

    /** The keys of the items ticked off now. A key is unique within a version. */
    Set<UUID> doneItems(UUID enrollmentId) {
        return jdbc.sql("SELECT checklist_key FROM checklist_progress WHERE enrollment_id = ? AND done_at IS NOT NULL")
                .param(enrollmentId)
                .query(UUID.class)
                .set();
    }

    /**
     * Every node of the learner, in any enrollment and status, that was completed or had an item first ticked off on the
     * given date, with all its items that were ever ticked off.
     */
    List<WorkMinutes.Counted> countedOn(UUID userId, LocalDate date) {
        record Row(UUID progressId, int estimate, LocalDate countedOn, LocalDate itemCountedOn, int itemMinutes) {
        }
        return jdbc.sql("""
                SELECT p.id, n.estimated_minutes, p.counted_on, c.counted_on AS item_counted_on,
                       i.estimated_minutes AS item_minutes
                FROM enrollments e
                JOIN node_progress p ON p.enrollment_id = e.id
                JOIN nodes n ON n.version_id = e.version_id AND n.node_key = p.node_key
                LEFT JOIN checklist_progress c ON c.enrollment_id = p.enrollment_id AND c.node_key = p.node_key
                    AND c.counted_on IS NOT NULL
                LEFT JOIN node_checklist_items i ON i.node_id = n.id AND i.checklist_key = c.checklist_key
                WHERE e.user_id = ? AND (p.counted_on = ? OR EXISTS (
                    SELECT 1 FROM checklist_progress t
                    WHERE t.enrollment_id = p.enrollment_id AND t.node_key = p.node_key AND t.counted_on = ?))
                """)
                .params(userId, date, date)
                .query((row, n) -> new Row(row.getObject("id", UUID.class), row.getInt("estimated_minutes"),
                        row.getObject("counted_on", LocalDate.class),
                        row.getObject("item_counted_on", LocalDate.class), row.getInt("item_minutes")))
                .list()
                .stream()
                .collect(Collectors.groupingBy(Row::progressId))
                .values()
                .stream()
                .map(rows -> new WorkMinutes.Counted(rows.getFirst().estimate(), rows.getFirst().countedOn(),
                        rows.stream()
                                .filter(row -> row.itemCountedOn() != null)
                                .map(row -> new WorkMinutes.CountedItem(row.itemCountedOn(), row.itemMinutes()))
                                .toList()))
                .toList();
    }

    /**
     * @param done      whether the item is ticked off now
     * @param countedOn the date it was first ticked off, or null if it never was
     */
    record Item(boolean done, LocalDate countedOn) {
    }

    /** Empty for an item that was never ticked off. */
    Optional<Item> item(UUID enrollmentId, UUID nodeKey, UUID itemKey) {
        return jdbc.sql("SELECT done_at IS NOT NULL AS done, counted_on FROM checklist_progress "
                + "WHERE enrollment_id = ? AND node_key = ? AND checklist_key = ?")
                .params(enrollmentId, nodeKey, itemKey)
                .query((row, n) -> new Item(row.getBoolean("done"), row.getObject("counted_on", LocalDate.class)))
                .optional();
    }

    /** Ticks an item off or clears it. The first date it was counted on stays. */
    void check(UUID enrollmentId, UUID nodeKey, UUID itemKey, boolean done, LocalDate today) {
        jdbc.sql("""
                INSERT INTO checklist_progress AS item
                    (enrollment_id, node_key, checklist_key, done_at, counted_on)
                VALUES (?, ?, ?, CASE WHEN ? THEN now() END, ?)
                ON CONFLICT (enrollment_id, node_key, checklist_key) DO UPDATE SET
                    done_at = excluded.done_at,
                    counted_on = COALESCE(item.counted_on, excluded.counted_on),
                    updated_at = now()
                """)
                .params(enrollmentId, nodeKey, itemKey, done, done ? Date.valueOf(today) : null)
                .update();
    }

    /** Writes what settling changed. */
    void write(UUID enrollmentId, Map<UUID, Transitions.Progress> changes) {
        changes.forEach((key, node) -> jdbc.sql("UPDATE node_progress SET state = ?, prerequisite_reopened = ?, "
                + "updated_at = now() WHERE enrollment_id = ? AND node_key = ?")
                .params(node.state().name(), node.prerequisiteReopened(), enrollmentId, key)
                .update());
    }

    /** Raises the progress revision, once for each real change, and returns it. */
    long revise(UUID enrollmentId, EnrollmentStatus status) {
        return jdbc.sql("UPDATE enrollments SET status = ?, progress_revision = progress_revision + 1, "
                + "updated_at = now() WHERE id = ? RETURNING progress_revision")
                .params(status.name(), enrollmentId)
                .query(Long.class)
                .single();
    }
}
