package com.questengine.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The users table on real PostgreSQL, migrated from empty. Starting the context also proves that the entity matches the
 * schema, because Hibernate validates it.
 */
@SpringBootTest
@Import(PostgresContainer.class)
class UserSchemaIT {

    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private UserRepository users;

    @BeforeEach
    void clear() {
        jdbc.sql("DELETE FROM users").update();
    }

    @Test
    void savedUsersGetAnIdDefaultsAndTimestamps() {
        User saved = users.saveAndFlush(new User("a@example.com", "ann", "{noop}x", "Asia/Kolkata", 60));

        User found = users.findByEmail("a@example.com").orElseThrow();
        assertThat(found.id()).isEqualTo(saved.id());
        assertThat(found.role()).isEqualTo(Role.USER);
        assertThat(found.totalXp()).isZero();
        assertThat(found.lastActiveDate()).isNull();
        assertThat(jdbc.sql("SELECT count(*) FROM users WHERE created_at IS NOT NULL AND updated_at IS NOT NULL")
                .query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void theDatabaseSuppliesDefaults() {
        insert("a@example.com", "ann");

        Map<String, Object> row = jdbc.sql("SELECT * FROM users").query().singleRow();
        assertThat(row).containsEntry("role", "USER")
                .containsEntry("current_streak", 0)
                .containsEntry("longest_streak", 0)
                .containsEntry("streak_freezes", 0)
                .containsEntry("total_xp", 0L)
                .containsEntry("last_active_date", null);
        assertThat(row.get("id")).isNotNull();
        assertThat(row.get("created_at")).isNotNull();
        assertThat(row.get("updated_at")).isNotNull();
    }

    @Test
    void emailIsUnique() {
        insert("a@example.com", "ann");
        assertThatThrownBy(() -> insert("a@example.com", "bob"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("users_email_key");
    }

    @Test
    void usernameIsUnique() {
        insert("a@example.com", "ann");
        assertThatThrownBy(() -> insert("b@example.com", "ann"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("users_username_key");
    }

    @ParameterizedTest
    @CsvSource({
            "email, A@example.com, users_email_lowercase",
            "username, Ann, users_username_format",
            "username, ab, users_username_format",
            "role, ROOT, users_role_known",
            "daily_budget_minutes, 0, users_daily_budget_range",
            "daily_budget_minutes, 1441, users_daily_budget_range",
            "streak_freezes, 3, users_streak_freezes_range",
            "streak_freezes, -1, users_streak_freezes_range",
            "current_streak, 1, users_streaks_range",
            "total_xp, -1, users_total_xp_range",
    })
    void invalidValuesAreRefused(String column, String value, String constraint) {
        insert("a@example.com", "ann");
        String literal = value.matches("-?\\d+") ? value : "'" + value + "'";
        assertThatThrownBy(() -> jdbc.sql("UPDATE users SET " + column + " = " + literal).update())
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining(constraint);
    }

    @Test
    void errorMessagesLeaveOutTheOffendingRow() {
        insert("a@example.com", "ann");
        assertThatThrownBy(() -> insert("a@example.com", "bob"))
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("a@example.com"));
    }

    private void insert(String email, String username) {
        jdbc.sql("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                        + "VALUES (?, ?, 'x', 'UTC', 60)")
                .params(email, username)
                .update();
    }
}
