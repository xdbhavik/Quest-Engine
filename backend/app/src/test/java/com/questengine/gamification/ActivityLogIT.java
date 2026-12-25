package com.questengine.gamification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.TestData;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** The daily activity log and its constraints on real PostgreSQL. */
@SpringBootTest
@Import(PostgresContainer.class)
class ActivityLogIT {

    private static final LocalDate DAY = LocalDate.of(2026, 3, 1);

    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private ActivityLog activity;
    @Autowired
    private TransactionTemplate transactions;

    private UUID user;

    @BeforeEach
    void account() {
        clear();
        user = jdbc.sql("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                + "VALUES ('a@example.com', 'ann', '{noop}x', 'UTC', 60) RETURNING id").query(UUID.class).single();
    }

    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM daily_activity_log").update();
        TestData.truncateRoadmaps(jdbc);
        jdbc.sql("DELETE FROM users").update();
    }

    @Test
    void aDayHasOneRowThatAddsUpAndStaysQualified() {
        record(DAY, 1, false);
        record(DAY, 1, true);
        record(DAY, 0, false);
        record(DAY.plusDays(1), 1, false);

        assertThat(rows()).containsExactly("2026-03-01 2 12 true", "2026-03-02 1 6 false");
    }

    @Test
    void itOnlyWritesInsideTheCallersTransaction() {
        assertThatThrownBy(() -> activity.record(user, DAY, 1, 5, true))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(rows()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"tasks_completed:daily_activity_log_tasks_not_negative",
            "xp_earned:daily_activity_log_xp_not_negative"})
    void negativeNumbersAreRefused(String columnAndConstraint) {
        String[] parts = columnAndConstraint.split(":");
        record(DAY, 1, true);

        refused(parts[1], "UPDATE daily_activity_log SET " + parts[0] + " = -1");
    }

    @Test
    void aUserAndADayAreUniqueAndTheUserMustExist() {
        record(DAY, 1, true);

        refused("daily_activity_log_day_key", "INSERT INTO daily_activity_log (user_id, activity_date) "
                + "SELECT user_id, activity_date FROM daily_activity_log");
        refused("daily_activity_log_user_fk", "INSERT INTO daily_activity_log (user_id, activity_date) "
                + "VALUES (gen_random_uuid(), '2026-03-01')");
    }

    private void record(LocalDate date, int tasks, boolean qualifying) {
        transactions.executeWithoutResult(status -> activity.record(user, date, tasks, tasks * 6, qualifying));
    }

    private List<String> rows() {
        return jdbc.sql("SELECT concat_ws(' ', activity_date, tasks_completed, xp_earned, qualifying::text) "
                + "FROM daily_activity_log ORDER BY activity_date").query(String.class).list();
    }

    private void refused(String constraint, String statement) {
        assertThatThrownBy(() -> jdbc.sql(statement).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }
}
