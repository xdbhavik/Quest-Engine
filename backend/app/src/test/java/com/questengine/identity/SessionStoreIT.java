package com.questengine.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.PostgresContainer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;

/** Sessions are kept in PostgreSQL, in the tables Flyway creates. */
@SpringBootTest
@Import(PostgresContainer.class)
class SessionStoreIT {

    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private SessionRepository<? extends Session> sessions;

    @Test
    void theMigrationMatchesTheLibrarySchema() throws Exception {
        assertThat(text("db/migration/V3__sessions.sql"))
                .isEqualTo(text("org/springframework/session/jdbc/schema-postgresql.sql"));
    }

    @Test
    void aSessionIsStoredAndDeleted() {
        roundTrip(sessions);
    }

    private <S extends Session> void roundTrip(SessionRepository<S> repository) {
        S session = repository.createSession();
        session.setAttribute("name", "value");
        repository.save(session);

        assertThat(rows(session.getId())).isEqualTo(1);
        S found = repository.findById(session.getId());
        assertThat(found.<String>getAttribute("name")).isEqualTo("value");
        assertThat(found.getMaxInactiveInterval()).isEqualTo(Duration.ofDays(7));

        repository.deleteById(session.getId());
        assertThat(repository.findById(session.getId())).isNull();
        assertThat(rows(session.getId())).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM spring_session_attributes").query(Integer.class).single()).isZero();
    }

    private int rows(String sessionId) {
        return jdbc.sql("SELECT count(*) FROM spring_session WHERE session_id = ?").param(sessionId)
                .query(Integer.class).single();
    }

    private static String text(String path) throws Exception {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
