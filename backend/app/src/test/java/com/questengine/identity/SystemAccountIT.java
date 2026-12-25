package com.questengine.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

/** The account that owns curated roadmaps (task 1.5.5). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@Import(PostgresContainer.class)
class SystemAccountIT {

    private static final String PASSWORD = "correct horse battery";

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private SystemAccount system;
    @Autowired
    private PasswordEncoder passwords;

    @BeforeEach
    void onlyTheSystemAccount() {
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jdbc.sql("DELETE FROM users").update();
        // The database is shared with other classes of the same configuration, which may leave sessions behind.
        jdbc.sql("DELETE FROM spring_session").update();
        system.ensure();
    }

    @Test
    void itIsCreatedOnceWithItsRole() {
        system.ensure();

        Map<String, Object> row = jdbc.sql("SELECT * FROM users").query().singleRow();
        assertThat(row).containsEntry("id", SystemAccount.ID)
                .containsEntry("username", "quest-engine")
                .containsEntry("email", "system@quest-engine.invalid")
                .containsEntry("role", "SYSTEM");
        assertThat((String) row.get("password_hash")).startsWith("{bcrypt}");
    }

    @Test
    void itCannotSignInEvenWithTheRightPassword() throws Exception {
        // A known password, so that only the role can be what refuses it.
        jdbc.sql("UPDATE users SET password_hash = ?").param(passwords.encode(PASSWORD)).update();
        ApiClient client = new ApiClient(port);

        var system = client.post("/api/auth/login",
                Map.of("email", "system@quest-engine.invalid", "password", PASSWORD));
        var unknown = client.post("/api/auth/login",
                Map.of("email", "nobody@quest-engine.invalid", "password", PASSWORD));

        ApiClient.assertError(system, 401, "INVALID_CREDENTIALS");
        assertThat(system.body()).isEqualTo(unknown.body());
        assertThat(client.cookie(ApiClient.SESSION)).isNull();
        assertThat(jdbc.sql("SELECT count(*) FROM spring_session").query(Integer.class).single()).isZero();
    }

    @Test
    void itsNameAndEmailAreTaken() throws Exception {
        ApiClient client = new ApiClient(port);

        var name = client.post("/api/auth/register",
                Map.of("email", "me@example.com", "username", "Quest-Engine", "password", PASSWORD));
        var email = client.post("/api/auth/register",
                Map.of("email", "System@Quest-Engine.invalid", "username", "someone", "password", PASSWORD));

        assertThat(ApiClient.assertError(name, 409, "CONFLICT").at("/details/field").asText()).isEqualTo("username");
        assertThat(ApiClient.assertError(email, 409, "CONFLICT").at("/details/field").asText()).isEqualTo("email");
        assertThat(jdbc.sql("SELECT count(*) FROM users").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void anAccountThatHoldsItsNameIsReportedAndLeftAlone() {
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                + "VALUES ('a@example.com', 'quest-engine', '{noop}x', 'UTC', 60)").update();

        assertThatThrownBy(system::ensure).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("quest-engine");

        assertThat(jdbc.sql("SELECT role FROM users").query(String.class).single()).isEqualTo("USER");
    }
}
