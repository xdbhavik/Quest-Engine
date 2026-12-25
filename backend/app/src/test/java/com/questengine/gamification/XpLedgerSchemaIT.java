package com.questengine.gamification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.TestData;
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
import org.springframework.transaction.support.TransactionTemplate;

/** The XP ledger's constraints and its refusal to change, on real PostgreSQL (task 1.9.1). */
@SpringBootTest
@Import(PostgresContainer.class)
class XpLedgerSchemaIT {

    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private TransactionTemplate transactions;

    private UUID ann;
    private UUID bob;

    @BeforeEach
    void rows() {
        clear();
        ann = learner("ann");
        bob = learner("bob");
    }

    @AfterEach
    void clear() {
        TestData.truncateRoadmaps(jdbc);
        jdbc.sql("DELETE FROM users").update();
    }

    @Test
    void oneThingIsPaidOnceForAnEnrollment() {
        refused("xp_ledger_award_key", "INSERT INTO xp_ledger (user_id, enrollment_id, node_key, reason, award_key, "
                + "amount) SELECT user_id, enrollment_id, node_key, reason, award_key, amount FROM xp_ledger");

        // The same key for another reason is another award.
        assertThat(jdbc.sql("INSERT INTO xp_ledger (user_id, enrollment_id, node_key, reason, award_key, amount) "
                + "SELECT user_id, enrollment_id, node_key, 'TIER', award_key, amount FROM xp_ledger "
                + "WHERE user_id = ?").param(ann).update()).isOne();
    }

    @ParameterizedTest
    @ValueSource(strings = {"'NODE', 'x', 0:xp_ledger_amount_positive", "'NODE', 'x', -5:xp_ledger_amount_positive",
            "'GIFT', 'x', 5:xp_ledger_reason_known"})
    void badRowsAreRefused(String valuesAndConstraint) {
        String[] parts = valuesAndConstraint.split(":");

        refused(parts[1], "INSERT INTO xp_ledger (user_id, enrollment_id, node_key, reason, award_key, amount) "
                + "SELECT user_id, id, gen_random_uuid(), " + parts[0] + " FROM enrollments");
    }

    @ParameterizedTest
    @ValueSource(strings = {"UPDATE xp_ledger SET amount = amount + 1", "DELETE FROM xp_ledger",
            "TRUNCATE xp_ledger", "TRUNCATE roadmaps CASCADE"})
    void rowsAreNeverChangedOrRemoved(String statement) {
        refused("append-only", statement);
        assertThat(amounts()).isEqualTo(20);
    }

    @Test
    void deletingAnAccountRemovesThatUsersRowsOnly() {
        transactions.executeWithoutResult(status -> {
            deleting(ann);
            assertThat(jdbc.sql("DELETE FROM xp_ledger WHERE user_id = ?").param(ann).update()).isOne();
        });

        assertThat(amounts()).isEqualTo(10);
        refused("append-only", "DELETE FROM xp_ledger");
    }

    @Test
    void theExceptionCoversNeitherAnotherUserNorAnUpdate() {
        for (String statement : new String[] {"DELETE FROM xp_ledger WHERE user_id = '" + bob + "'",
                "UPDATE xp_ledger SET amount = 1", "TRUNCATE xp_ledger"}) {
            assertThatThrownBy(() -> transactions.executeWithoutResult(status -> {
                deleting(ann);
                jdbc.sql(statement).update();
            })).as(statement).hasMessageContaining("append-only");
        }
        assertThat(amounts()).isEqualTo(20);
    }

    private void deleting(UUID user) {
        jdbc.sql("SELECT set_config('quest_engine.deleting_user', ?, true)").param(user.toString())
                .query(String.class).single();
    }

    /** An account with a roadmap, an enrollment in it and one award of 10. */
    private UUID learner(String name) {
        UUID user = id("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                + "VALUES ('" + name + "@example.com', '" + name + "', '{noop}x', 'UTC', 60) RETURNING id");
        UUID roadmap = id("INSERT INTO roadmaps (owner_id, title) VALUES ('" + user + "', 't') RETURNING id");
        UUID version = id("INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) VALUES ('" + roadmap
                + "', 1, 'USER') RETURNING id");
        UUID enrollment = id("INSERT INTO enrollments (user_id, roadmap_id, version_id, plan_source, "
                + "starting_level, daily_minutes) VALUES ('" + user + "', '" + roadmap + "', '" + version
                + "', 'MANUAL', 'BEGINNER', 60) RETURNING id");
        jdbc.sql("INSERT INTO xp_ledger (user_id, enrollment_id, node_key, reason, award_key, amount) "
                + "VALUES (?, ?, gen_random_uuid(), 'NODE', 'a', 10)").params(user, enrollment).update();
        return user;
    }

    private UUID id(String sql) {
        return jdbc.sql(sql).query(UUID.class).single();
    }

    private long amounts() {
        return jdbc.sql("SELECT coalesce(sum(amount), 0) FROM xp_ledger").query(Long.class).single();
    }

    private void refused(String reason, String statement) {
        assertThatThrownBy(() -> jdbc.sql(statement).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(reason);
    }
}
