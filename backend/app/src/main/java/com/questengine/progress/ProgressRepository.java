package com.questengine.progress;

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

    /** Raises the progress revision, once for each real change, and returns it. */
    long revise(UUID enrollmentId, EnrollmentStatus status) {
        return jdbc.sql("UPDATE enrollments SET status = ?, progress_revision = progress_revision + 1, "
                + "updated_at = now() WHERE id = ? RETURNING progress_revision")
                .params(status.name(), enrollmentId)
                .query(Long.class)
                .single();
    }
}
