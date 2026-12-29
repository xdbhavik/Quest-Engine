package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** What the job table accepts and refuses. */
@SpringBootTest
@Import(PostgresContainer.class)
class GenerationJobSchemaIT {

    private static final String INSERT = """
            INSERT INTO generation_jobs (user_id, kind, input_json, client_request_key, deadline_at)
            VALUES (?, 'GENERATE', '{}', ?, now() + interval '3 minutes')
            """;

    @Autowired
    private JdbcClient jdbc;
    private UUID user;

    @BeforeEach
    void account() {
        clear();
        user = jdbc.sql("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                        + "VALUES ('a@example.com', 'ann', '{noop}x', 'UTC', 60) RETURNING id")
                .query(UUID.class).single();
        jdbc.sql(INSERT).params(user, "one").update();
    }

    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM generation_jobs").update();
        jdbc.sql("DELETE FROM users").update();
    }

    @Test
    void aJobStartsQueuedWithoutAttemptsOrALease() {
        Map<String, Object> row = jdbc.sql("SELECT * FROM generation_jobs").query().singleRow();
        assertThat(row).containsEntry("status", "QUEUED").containsEntry("attempts", 0)
                .containsEntry("lease_owner", null).containsEntry("result_version_id", null);
        assertThat(row.get("created_at")).isNotNull();
    }

    @Test
    void aRequestKeyIsUsedOncePerUser() {
        refused("generation_jobs_request_key", INSERT, user, "one");
    }

    @Test
    void kindAndStatusMustBeKnown() {
        refused("generation_jobs_kind_known", "UPDATE generation_jobs SET kind = 'OTHER'");
        refused("generation_jobs_status_known", "UPDATE generation_jobs SET status = 'DONE'");
        refused("generation_jobs_attempts_not_negative", "UPDATE generation_jobs SET attempts = -1");
    }

    @Test
    void onlyARunningJobHasALeaseAndItHasTheWholeOfIt() {
        refused("generation_jobs_lease_while_running", "UPDATE generation_jobs SET status = 'RUNNING'");
        refused("generation_jobs_lease_while_running", "UPDATE generation_jobs SET lease_owner = gen_random_uuid()");
        refused("generation_jobs_lease_while_running",
                "UPDATE generation_jobs SET status = 'RUNNING', lease_owner = gen_random_uuid()");
        jdbc.sql("UPDATE generation_jobs SET status = 'RUNNING', lease_owner = gen_random_uuid(), "
                + "lease_expires_at = now()").update();
    }

    @Test
    void aFailureNamesItsErrorAndOnlyASuccessHasAResult() {
        refused("generation_jobs_failed_has_error", "UPDATE generation_jobs SET status = 'FAILED'");
        refused("generation_jobs_failed_has_error", "UPDATE generation_jobs SET error_code = 'X'");
        refused("generation_jobs_details_have_code", "UPDATE generation_jobs SET error_details = '{}'");
        refused("generation_jobs_result_when_succeeded",
                "UPDATE generation_jobs SET result_version_id = gen_random_uuid()");
    }

    @Test
    void aJobNeedsItsOwnerAndARealResult() {
        refused("generation_jobs_user_fk", INSERT, UUID.randomUUID(), "two");
        refused("generation_jobs_result_fk",
                "UPDATE generation_jobs SET status = 'SUCCEEDED', result_version_id = gen_random_uuid()");
    }

    private void refused(String constraint, String sql, Object... params) {
        assertThatThrownBy(() -> jdbc.sql(sql).params(params).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }
}
