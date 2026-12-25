package com.questengine.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.PostgresContainer;
import com.questengine.QuestEngineApplication;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Instances starting together on an empty database make one system account. */
@Testcontainers
class SystemAccountTwoInstanceIT {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(PostgresContainer.IMAGE);

    @Test
    void twoInstancesMakeOneAccount() throws Exception {
        try (ConfigurableApplicationContext first = start(); ConfigurableApplicationContext other = start()) {
            JdbcClient jdbc = first.getBean(JdbcClient.class);
            assertThat(count(jdbc)).as("created at startup").isEqualTo(1);
            jdbc.sql("DELETE FROM users").update();

            // Both find it missing and insert at once, many times over.
            try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
                for (int round = 0; round < 10; round++) {
                    jdbc.sql("DELETE FROM users").update();
                    CompletableFuture.allOf(
                            CompletableFuture.runAsync(first.getBean(SystemAccount.class)::ensure, threads),
                            CompletableFuture.runAsync(other.getBean(SystemAccount.class)::ensure, threads))
                            .get(30, TimeUnit.SECONDS);
                    assertThat(count(jdbc)).isEqualTo(1);
                }
            }
        }
    }

    private static int count(JdbcClient jdbc) {
        return jdbc.sql("SELECT count(*) FROM users").query(Integer.class).single();
    }

    private static ConfigurableApplicationContext start() {
        return SpringApplication.run(QuestEngineApplication.class,
                "--server.port=0",
                "--management.server.port=0",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword());
    }
}
