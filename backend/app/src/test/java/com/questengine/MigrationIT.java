package com.questengine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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

    private Flyway flyway(String location) {
        return Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations(location)
                .load();
    }
}
