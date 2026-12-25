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

    Enrollment insert(UUID userId, UUID roadmapId, PlanSource source, EnrollRequest request, int dailyMinutes) {
        return jdbc.sql("INSERT INTO enrollments (user_id, roadmap_id, version_id, plan_source, starting_level, "
                + "target_date, daily_minutes, free_only, resource_language) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING *")
                .param(userId)
                .param(roadmapId)
                .param(request.versionId())
                .param(source.name())
                .param(request.startingLevel().name())
                .param(request.targetDate() == null ? null : Date.valueOf(request.targetDate()))
                .param(dailyMinutes)
                .param(Boolean.TRUE.equals(request.freeOnly()))
                .param(request.language())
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
                row.getTimestamp("started_at").toInstant());
    }
}
