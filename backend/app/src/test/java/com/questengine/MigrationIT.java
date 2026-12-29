package com.questengine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.stream.Stream;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Applies every migration to real PostgreSQL, from empty and from the previous release. */
@Testcontainers
class MigrationIT {

    static final String PREVIOUS = "QUEST_ENGINE_PREVIOUS_MIGRATIONS";

    // Not static: each test starts from its own empty database.
    @Container
    private final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(PostgresContainer.IMAGE);

    @Test
    void migratesFromAnEmptyDatabase() {
        Flyway current = flyway("classpath:db/migration");
        assertThat(current.migrate().migrationsExecuted).isPositive();
        assertThat(current.info().pending()).isEmpty();
        assertThat(current.migrate().migrationsExecuted).as("second run").isZero();
    }

    @Test
    void migratesFromThePreviousRelease() throws IOException {
        String directory = System.getenv(PREVIOUS);
        Assumptions.assumeTrue(directory != null && !directory.isBlank(),
                "SKIPPED: no previous release exists yet. CI sets " + PREVIOUS + " once a v* tag exists.");
        try (Stream<Path> files = Files.list(Path.of(directory))) {
            assertThat(files.filter(f -> f.toString().endsWith(".sql"))).as("migrations in " + directory).isNotEmpty();
        }
        flyway("filesystem:" + directory).migrate();

        // Migrating also validates checksums, so editing a released migration fails here.
        Flyway current = flyway("classpath:db/migration");
        current.migrate();
        assertThat(current.info().pending()).isEmpty();
    }

    @Test
    void upgradesADatabaseThatAlreadyHasAccounts() throws SQLException {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("4")
                .load()
                .migrate();
        execute("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                + "VALUES ('a@example.com', 'ann', '{noop}x', 'UTC', 60)");

        Flyway current = flyway("classpath:db/migration");
        assertThat(current.migrate().migrationsExecuted).isPositive();
        assertThat(current.info().pending()).isEmpty();

        // The account is still there, and can own a roadmap.
        assertThat(execute("INSERT INTO roadmaps (owner_id, title) SELECT id, 't' FROM users")).isEqualTo(1);
    }

    @Test
    void upgradesADatabaseThatAlreadyHasRoadmaps() throws SQLException {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("5")
                .load()
                .migrate();
        execute("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes, role) "
                + "VALUES ('a@example.com', 'ann', '{noop}x', 'UTC', 60, 'ADMIN')");
        execute("INSERT INTO roadmaps (owner_id, title) SELECT id, 't' FROM users");

        Flyway current = flyway("classpath:db/migration");
        assertThat(current.migrate().migrationsExecuted).isPositive();
        assertThat(current.info().pending()).isEmpty();

        // The rows are still there, the new role is accepted and the roadmap can be listed in the catalog.
        assertThat(execute("UPDATE users SET role = 'SYSTEM' WHERE role = 'ADMIN'")).isEqualTo(1);
        assertThat(execute("INSERT INTO catalog_entries (template_key, goal, roadmap_id) "
                + "SELECT 'made-up', 'A goal', id FROM roadmaps")).isEqualTo(1);
    }

    @Test
    void upgradesADatabaseThatAlreadyHasRoadmapVersions() throws SQLException {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("6")
                .load()
                .migrate();
        execute("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                + "VALUES ('a@example.com', 'ann', '{noop}x', 'UTC', 60)");
        execute("INSERT INTO roadmaps (owner_id, title) SELECT id, 't' FROM users");
        execute("INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) "
                + "SELECT id, 1, 'USER' FROM roadmaps");

        Flyway current = flyway("classpath:db/migration");
        assertThat(current.migrate().migrationsExecuted).isPositive();
        assertThat(current.info().pending()).isEmpty();

        // The version is still there, can be enrolled in, and can name the enrollment it was made for.
        assertThat(execute("INSERT INTO enrollments (user_id, roadmap_id, version_id, plan_source, starting_level, "
                + "daily_minutes) SELECT r.owner_id, r.id, v.id, 'MANUAL', 'BEGINNER', 60 "
                + "FROM roadmaps r JOIN roadmap_versions v ON v.roadmap_id = r.id")).isEqualTo(1);
        assertThat(execute("UPDATE roadmap_versions SET enrollment_scope_id = (SELECT id FROM enrollments)"))
                .isEqualTo(1);
    }

    @Test
    void upgradesADatabaseThatAlreadyHasProgress() throws SQLException {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("7")
                .load()
                .migrate();
        execute("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                + "VALUES ('a@example.com', 'ann', '{noop}x', 'UTC', 60)");
        execute("INSERT INTO roadmaps (owner_id, title) SELECT id, 't' FROM users");
        execute("INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) "
                + "SELECT id, 1, 'USER' FROM roadmaps");
        execute("INSERT INTO enrollments (user_id, roadmap_id, version_id, plan_source, starting_level, "
                + "daily_minutes) SELECT r.owner_id, r.id, v.id, 'MANUAL', 'BEGINNER', 60 "
                + "FROM roadmaps r JOIN roadmap_versions v ON v.roadmap_id = r.id");
        execute("INSERT INTO node_progress (enrollment_id, node_key, state) "
                + "SELECT id, gen_random_uuid(), 'AVAILABLE' FROM enrollments");
        execute("INSERT INTO checklist_progress (enrollment_id, node_key, checklist_key, done_at) "
                + "SELECT id, gen_random_uuid(), gen_random_uuid(), now() FROM enrollments");

        Flyway current = flyway("classpath:db/migration");
        assertThat(current.migrate().migrationsExecuted).isPositive();
        assertThat(current.info().pending()).isEmpty();

        // The rows are still there, not yet counted; an item can now be cleared, and a day recorded.
        assertThat(execute("UPDATE node_progress SET state = 'IN_PROGRESS' WHERE counted_on IS NULL")).isEqualTo(1);
        assertThat(execute("UPDATE checklist_progress SET done_at = NULL WHERE counted_on IS NULL")).isEqualTo(1);
        assertThat(execute("INSERT INTO daily_activity_log (user_id, activity_date) "
                + "SELECT id, DATE '2026-03-01' FROM users")).isEqualTo(1);
    }

    @Test
    void upgradesADatabaseThatAlreadyHasActivity() throws SQLException {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("8")
                .load()
                .migrate();
        execute("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                + "VALUES ('a@example.com', 'ann', '{noop}x', 'UTC', 60)");
        execute("INSERT INTO roadmaps (owner_id, title) SELECT id, 't' FROM users");
        execute("INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) "
                + "SELECT id, 1, 'USER' FROM roadmaps");
        execute("INSERT INTO enrollments (user_id, roadmap_id, version_id, plan_source, starting_level, "
                + "daily_minutes) SELECT r.owner_id, r.id, v.id, 'MANUAL', 'BEGINNER', 60 "
                + "FROM roadmaps r JOIN roadmap_versions v ON v.roadmap_id = r.id");
        execute("INSERT INTO daily_activity_log (user_id, activity_date, tasks_completed) "
                + "SELECT id, DATE '2026-03-01', 1 FROM users");

        Flyway current = flyway("classpath:db/migration");
        assertThat(current.migrate().migrationsExecuted).isPositive();
        assertThat(current.info().pending()).isEmpty();

        // Nothing is backfilled, and an award can now be recorded.
        assertThat(execute("UPDATE daily_activity_log SET updated_at = now() WHERE xp_earned = 0")).isEqualTo(1);
        assertThat(execute("INSERT INTO xp_ledger (user_id, enrollment_id, node_key, reason, award_key, amount) "
                + "SELECT user_id, id, gen_random_uuid(), 'NODE', 'a', 5 FROM enrollments")).isEqualTo(1);
    }

    @Test
    void upgradesADatabaseThatAlreadyHasJobs() throws SQLException {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("11")
                .load()
                .migrate();
        execute("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                + "VALUES ('a@example.com', 'ann', '{noop}x', 'UTC', 60)");
        execute("INSERT INTO roadmaps (owner_id, title) SELECT id, 't' FROM users");
        execute("INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) "
                + "SELECT id, 1, 'USER' FROM roadmaps");
        execute("INSERT INTO enrollments (user_id, roadmap_id, version_id, plan_source, starting_level, "
                + "daily_minutes) SELECT r.owner_id, r.id, v.id, 'MANUAL', 'BEGINNER', 60 "
                + "FROM roadmaps r JOIN roadmap_versions v ON v.roadmap_id = r.id");
        execute("INSERT INTO generation_jobs (user_id, kind, input_json, client_request_key, deadline_at) "
                + "SELECT id, 'GENERATE', '{}', 'one', now() FROM users");

        Flyway current = flyway("classpath:db/migration");
        assertThat(current.migrate().migrationsExecuted).isPositive();
        assertThat(current.info().pending()).isEmpty();

        // The account shares nothing and has accepted nothing, and can now accept a policy.
        assertThat(execute("UPDATE users SET updated_at = now() WHERE cache_sharing_since IS NULL")).isEqualTo(1);
        assertThat(execute("INSERT INTO policy_acceptances (user_id, version) SELECT id, 1 FROM users")).isEqualTo(1);
        // No version is called a copy from the cache, and one now can be.
        assertThat(execute("UPDATE roadmap_versions SET origin = 'CACHE' WHERE origin IS NULL")).isEqualTo(1);
        assertThat(execute("UPDATE enrollments SET plan_source = 'CACHED' WHERE plan_source = 'MANUAL'"))
                .isEqualTo(1);
    }

    private int execute(String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                Statement statement = connection.createStatement()) {
            return statement.executeUpdate(sql);
        }
    }

    private Flyway flyway(String location) {
        return Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations(location)
                .load();
    }
}
