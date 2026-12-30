package com.questengine.progress;

import com.questengine.blueprint.StartingLevel;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The progress tables. It checks no permission: callers pass the signed-in user's ID. */
@Component
class EnrollmentRepository {

    private final JdbcClient jdbc;
    private final JdbcTemplate batches;

    EnrollmentRepository(JdbcClient jdbc, JdbcTemplate batches) {
        this.jdbc = jdbc;
        this.batches = batches;
    }

    /** The learner's active or paused enrollment in a roadmap. */
    Optional<UUID> live(UUID userId, UUID roadmapId) {
        return jdbc.sql("SELECT id FROM enrollments WHERE user_id = ? AND roadmap_id = ? "
                + "AND status IN ('ACTIVE', 'PAUSED')")
                .params(userId, roadmapId)
                .query(UUID.class)
                .optional();
    }

    /** An enrollment and whose it is, for the owner check. */
    record Owned(UUID userId, Enrollment enrollment) {
    }

    Optional<Owned> find(UUID id) {
        return jdbc.sql("SELECT * FROM enrollments WHERE id = ?")
                .param(id)
                .query((row, n) -> new Owned(row.getObject("user_id", UUID.class), map(row)))
                .optional();
    }

    /** As {@link #find}, holding the row until the transaction ends. Lock the user row first. */
    Optional<Owned> lock(UUID id) {
        return jdbc.sql("SELECT * FROM enrollments WHERE id = ? FOR UPDATE")
                .param(id)
                .query((row, n) -> new Owned(row.getObject("user_id", UUID.class), map(row)))
                .optional();
    }

    /** Writes the new values and raises the progress revision. */
    Enrollment change(UUID id, int dailyMinutes, LocalDate targetDate, EnrollmentStatus status) {
        return jdbc.sql("UPDATE enrollments SET daily_minutes = ?, target_date = ?, status = ?, "
                + "progress_revision = progress_revision + 1, updated_at = now() WHERE id = ? RETURNING *")
                .param(dailyMinutes)
                .param(targetDate == null ? null : Date.valueOf(targetDate))
                .param(status.name())
                .param(id)
                .query((row, n) -> map(row))
                .single();
    }

    /** The learner's enrollments, newest start first. The ID settles ties, so that pages do not overlap. */
    List<Enrollment> ofUser(UUID userId, int limit, long offset) {
        return jdbc.sql("SELECT * FROM enrollments WHERE user_id = ? ORDER BY started_at DESC, id LIMIT ? OFFSET ?")
                .params(userId, limit, offset)
                .query((row, n) -> map(row))
                .list();
    }

    /** The enrollments whose work belongs in the daily queue. */
    List<Enrollment> active(UUID userId) {
        return jdbc.sql("SELECT * FROM enrollments WHERE user_id = ? AND status = 'ACTIVE' ORDER BY id")
                .param(userId)
                .query((row, n) -> map(row))
                .list();
    }

    Set<UUID> credits(UUID enrollmentId) {
        return jdbc.sql("SELECT node_key FROM placement_credits WHERE enrollment_id = ?")
                .param(enrollmentId)
                .query(UUID.class)
                .set();
    }

    /**
     * @param healthNotice null for none. The words that an earlier run of the same roadmap was shown with are then kept,
     *                     so that starting it again does not lose them
     */
    Enrollment insert(UUID userId, UUID roadmapId, PlanSource source, EnrollRequest request, int dailyMinutes,
            String healthNotice) {
        return jdbc.sql("INSERT INTO enrollments (user_id, roadmap_id, version_id, plan_source, starting_level, "
                + "target_date, daily_minutes, free_only, resource_language, health_notice) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, coalesce(CAST(? AS varchar), (SELECT health_notice "
                + "FROM enrollments WHERE user_id = ? AND roadmap_id = ? AND health_notice IS NOT NULL "
                + "ORDER BY started_at DESC LIMIT 1))) RETURNING *")
                .param(userId)
                .param(roadmapId)
                .param(request.versionId())
                .param(source.name())
                .param(request.startingLevel().name())
                .param(request.targetDate() == null ? null : Date.valueOf(request.targetDate()))
                .param(dailyMinutes)
                .param(Boolean.TRUE.equals(request.freeOnly()))
                .param(request.language())
                .param(healthNotice)
                .param(userId)
                .param(roadmapId)
                .query((row, n) -> map(row))
                .single();
    }

    void insertCredits(UUID enrollmentId, Set<UUID> nodeKeys) {
        List<Object[]> rows = nodeKeys.stream().map(key -> new Object[] {enrollmentId, key}).toList();
        batches.batchUpdate("INSERT INTO placement_credits (enrollment_id, node_key, basis) "
                + "VALUES (?, ?, 'SELF_CONFIRMED')", rows);
    }

    void insertProgress(UUID enrollmentId, Map<UUID, NodeState> states) {
        List<Object[]> rows = states.entrySet().stream()
                .map(node -> new Object[] {enrollmentId, node.getKey(), node.getValue().name()})
                .toList();
        batches.batchUpdate("INSERT INTO node_progress (enrollment_id, node_key, state) VALUES (?, ?, ?)", rows);
    }

    private static Enrollment map(ResultSet row) throws SQLException {
        LocalDate target = row.getObject("target_date", LocalDate.class);
        return new Enrollment(row.getObject("id", UUID.class), row.getObject("roadmap_id", UUID.class),
                row.getObject("version_id", UUID.class), EnrollmentStatus.valueOf(row.getString("status")),
                PlanSource.valueOf(row.getString("plan_source")),
                StartingLevel.valueOf(row.getString("starting_level")), target, row.getInt("daily_minutes"),
                row.getBoolean("free_only"), row.getString("resource_language"), row.getLong("progress_revision"),
                row.getTimestamp("started_at").toInstant(), row.getString("health_notice"));
    }
}
