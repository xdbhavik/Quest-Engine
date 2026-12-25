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
