package com.questengine.progress;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.TestData;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The keys and checks of the progress tables on real PostgreSQL, migrated from empty. */
@SpringBootTest
@Import(PostgresContainer.class)
class EnrollmentSchemaIT {

    @Autowired
    private JdbcClient jdbc;

    private UUID user;
    private UUID roadmap;
    private UUID version;
    private UUID enrollment;

    @BeforeEach
    void rows() {
        clear();
        user = id("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                + "VALUES ('a@example.com', 'ann', '{noop}x', 'UTC', 60) RETURNING id");
        roadmap = roadmap();
        version = version(roadmap);
        enrollment = enroll(roadmap, version, "ACTIVE");
    }

    /** Other test classes share the database and delete users, which enrollments would block. */
    @AfterEach
    void clear() {
        TestData.truncateRoadmaps(jdbc);
        jdbc.sql("DELETE FROM users").update();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "PAUSED"})
    void thereIsOneLiveEnrollmentPerLearnerAndRoadmap(String status) {
        refused("enrollments_live_key", () -> enroll(roadmap, version, status));
    }

    @Test
    void finishedAndAbandonedEnrollmentsDoNotBlockANewStart() {
        enroll(roadmap, version, "COMPLETED");
        enroll(roadmap, version, "ABANDONED");
        jdbc.sql("UPDATE enrollments SET status = 'ABANDONED' WHERE id = ?").param(enrollment).update();
        enroll(roadmap, version, "ACTIVE");
    }

    @Test
    void theVersionMustBelongToTheRoadmap() {
        UUID other = roadmap();

        refused("enrollments_version_fk", () -> enroll(other, version, "ACTIVE"));
    }

    @ParameterizedTest
    @CsvSource({
        "status, DONE, enrollments_status_known",
        "plan_source, AI, enrollments_plan_source_known",
        "starting_level, EXPERT, enrollments_starting_level_known"})
    void unknownValuesAreRefused(String column, String value, String constraint) {
        refused(constraint, () -> jdbc.sql("UPDATE enrollments SET " + column + " = ?").param(value).update());
    }

    @ParameterizedTest
    @CsvSource({
        "daily_minutes, 0, enrollments_daily_minutes_range",
        "daily_minutes, 1441, enrollments_daily_minutes_range",
        "progress_revision, -1, enrollments_progress_revision_not_negative"})
    void numbersOutOfRangeAreRefused(String column, int value, String constraint) {
        refused(constraint, () -> jdbc.sql("UPDATE enrollments SET " + column + " = ?").param(value).update());
    }

    @Test
    void aNodeAChecklistItemAndACreditAreRecordedOnce() {
        UUID node = UUID.randomUUID();
        UUID item = UUID.randomUUID();
        String progress = "INSERT INTO node_progress (enrollment_id, node_key, state) VALUES (?, ?, 'LOCKED')";
        String checked = "INSERT INTO checklist_progress (enrollment_id, node_key, checklist_key, done_at) "
                + "VALUES (?, ?, ?, now())";
        String credit = "INSERT INTO placement_credits (enrollment_id, node_key, basis) "
                + "VALUES (?, ?, 'SELF_CONFIRMED')";
        jdbc.sql(progress).params(enrollment, node).update();
        jdbc.sql(checked).params(enrollment, node, item).update();
        jdbc.sql(credit).params(enrollment, node).update();

        refused("node_progress_node_key", () -> jdbc.sql(progress).params(enrollment, node).update());
        refused("checklist_progress_item_key", () -> jdbc.sql(checked).params(enrollment, node, item).update());
        refused("placement_credits_node_key", () -> jdbc.sql(credit).params(enrollment, node).update());
    }

    @Test
    void progressNeedsAnEnrollmentAndAKnownState() {
        refused("node_progress_enrollment_fk", () -> jdbc.sql(
                "INSERT INTO node_progress (enrollment_id, node_key, state) VALUES (?, ?, 'LOCKED')")
                .params(UUID.randomUUID(), UUID.randomUUID()).update());
        refused("node_progress_state_known", () -> jdbc.sql(
                "INSERT INTO node_progress (enrollment_id, node_key, state) VALUES (?, ?, 'CREDITED')")
                .params(enrollment, UUID.randomUUID()).update());
    }

    @Test
    void aVersionCanOnlyNameAnEnrollmentThatExists() {
        refused("roadmap_versions_enrollment_scope_fk", () -> jdbc.sql(
                "UPDATE roadmap_versions SET enrollment_scope_id = ?").param(UUID.randomUUID()).update());
    }

    private static void refused(String constraint, Runnable statement) {
        assertThatThrownBy(statement::run)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    private UUID roadmap() {
        return jdbc.sql("INSERT INTO roadmaps (owner_id, title) VALUES (?, 't') RETURNING id")
                .param(user).query(UUID.class).single();
    }

    private UUID version(UUID of) {
        return jdbc.sql("INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) "
                + "VALUES (?, 1, 'USER') RETURNING id").param(of).query(UUID.class).single();
    }

    private UUID enroll(UUID of, UUID pinned, String status) {
        return jdbc.sql("INSERT INTO enrollments (user_id, roadmap_id, version_id, status, plan_source, "
                + "starting_level, daily_minutes) VALUES (?, ?, ?, ?, 'MANUAL', 'BEGINNER', 60) RETURNING id")
                .params(user, of, pinned, status).query(UUID.class).single();
    }

    private UUID id(String sql) {
        return jdbc.sql(sql).query(UUID.class).single();
    }
}
