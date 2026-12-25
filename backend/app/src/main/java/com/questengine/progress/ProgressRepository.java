package com.questengine.progress;

import java.time.LocalDate;
import java.util.Map;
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
