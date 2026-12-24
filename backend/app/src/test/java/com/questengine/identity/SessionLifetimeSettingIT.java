package com.questengine.identity;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.QuestEngineApplication;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** A session lifetime that cannot work stops the app at startup rather than refusing every sign-in. */
@Testcontainers
class SessionLifetimeSettingIT {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(PostgresContainer.IMAGE);

    @ParameterizedTest
    @ValueSource(strings = {"0s", "-1s"})
    void aLifetimeThatIsNotPositiveStopsStartup(String maxAge) {
        assertThatThrownBy(() -> SpringApplication.run(QuestEngineApplication.class,
                "--server.port=0",
                "--management.server.port=0",
                "--server.servlet.session.cookie.max-age=" + maxAge,
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword())
                .close())
                .hasStackTraceContaining("server.servlet.session.cookie.max-age must be set and positive");
    }
}
