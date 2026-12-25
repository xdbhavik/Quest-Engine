package com.questengine.blueprint;

import static com.questengine.blueprint.TemplateSamples.template;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.TestData;
import com.questengine.QuestEngineApplication;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Loading as part of startup, and on two instances at once. */
@Testcontainers
class TemplateStartupIT {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(PostgresContainer.IMAGE);

    @TempDir
    private Path temp;

    @Test
    void startupLoadsTheCatalogAndTwoInstancesMakeOneVersion() throws Exception {
        CatalogFiles files = new CatalogFiles(temp).approved(template("made-up", 1));
        try (ConfigurableApplicationContext first = start(files.location());
                ConfigurableApplicationContext other = start(files.location())) {
            JdbcClient jdbc = first.getBean(JdbcClient.class);
            // Loaded by the time startup returned, and not again by the second instance.
            assertThat(count(jdbc, "roadmap_versions")).isEqualTo(1);

            TestData.truncateRoadmaps(jdbc);
            loadAtOnce(jdbc, first, other, files);

            assertThat(count(jdbc, "roadmaps")).isEqualTo(1);
            assertThat(count(jdbc, "roadmap_versions")).isEqualTo(1);
            assertThat(count(jdbc, "template_versions")).isEqualTo(1);

            // The same for a second version of a template that is already there.
            files.approved(template("made-up", 2));
            loadAtOnce(jdbc, first, other, files);

            assertThat(count(jdbc, "roadmaps")).isEqualTo(1);
            assertThat(count(jdbc, "roadmap_versions")).isEqualTo(2);
        }
    }

    @Test
    void aDatabaseFailureStopsStartup() throws Exception {
        CatalogFiles files = new CatalogFiles(temp).approved(template("another", 1));
        start("classpath:no-catalog/").close();
        execute("CREATE OR REPLACE FUNCTION fail_midway() RETURNS trigger LANGUAGE plpgsql AS "
                + "'BEGIN RAISE EXCEPTION ''made to fail''; END'");
        execute("CREATE TRIGGER fail_midway BEFORE INSERT ON catalog_entries FOR EACH ROW "
                + "EXECUTE FUNCTION fail_midway()");
        try {
            assertThatThrownBy(() -> start(files.location()).close()).hasStackTraceContaining("made to fail");
        } finally {
            execute("DROP TRIGGER fail_midway ON catalog_entries");
        }
    }

    /**
     * Holds the template's lock until both instances are waiting for it, so that both have found the version missing
     * before either writes it.
     */
    private static void loadAtOnce(JdbcClient jdbc, ConfigurableApplicationContext first,
            ConfigurableApplicationContext other, CatalogFiles files) throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(2);
                Connection holder = connect(); Statement lock = holder.createStatement()) {
            holder.setAutoCommit(false);
            lock.execute("SELECT pg_advisory_xact_lock(hashtextextended('catalog:made-up', 0))");
            CompletableFuture<Void> one = CompletableFuture.runAsync(
                    () -> first.getBean(TemplateLoader.class).load(files.location()), threads);
            CompletableFuture<Void> two = CompletableFuture.runAsync(
                    () -> other.getBean(TemplateLoader.class).load(files.location()), threads);
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (jdbc.sql("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted")
                    .query(Integer.class).single() < 2) {
                assertThat(System.nanoTime()).as("both instances waiting for the lock").isLessThan(deadline);
                Thread.sleep(20);
            }
            holder.commit();
            CompletableFuture.allOf(one, two).get(30, TimeUnit.SECONDS);
        }
    }

    private static Connection connect() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static void execute(String sql) throws Exception {
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static int count(JdbcClient jdbc, String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }

    private static ConfigurableApplicationContext start(String catalog) {
        return SpringApplication.run(QuestEngineApplication.class,
                "--server.port=0",
                "--management.server.port=0",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--quest-engine.catalog.location=" + catalog);
    }
}
