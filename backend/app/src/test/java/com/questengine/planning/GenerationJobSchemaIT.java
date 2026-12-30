package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.TestData;
import java.util.List;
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
            INSERT INTO generation_jobs (user_id, model, key_source, allowance_id, attempt_cost_max, kind, input_json, client_request_key,
                deadline_at)
            VALUES (?, 'made-up', 'OURS', ?, 0.5, 'GENERATE', '{}', ?, now() + interval '3 minutes')
            """;

    @Autowired
    private JdbcClient jdbc;
    private UUID user;
    private UUID allowance;

    @BeforeEach
    void account() {
        clear();
        user = jdbc.sql("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                        + "VALUES ('a@example.com', 'ann', '{noop}x', 'UTC', 60) RETURNING id")
                .query(UUID.class).single();
        allowance = Jobs.allowance(jdbc, user, 1);
        jdbc.sql(INSERT).params(user, allowance, "one").update();
    }

    @AfterEach
    void clear() {
        TestData.truncateRoadmaps(jdbc);
        Jobs.clear(jdbc);
    }

    @Test
    void aJobStartsQueuedWithoutAttemptsOrALease() {
        Map<String, Object> row = jdbc.sql("SELECT * FROM generation_jobs").query().singleRow();
        assertThat(row).containsEntry("status", "QUEUED").containsEntry("attempts", 0)
                .containsEntry("lease_owner", null).containsEntry("result_version_id", null)
                .containsEntry("safety_version", null).containsEntry("health_related", false)
                .containsEntry("health_notice", null);
        assertThat(row.get("created_at")).isNotNull();
    }

    @Test
    void aRequestKeyIsUsedOncePerUser() {
        refused("generation_jobs_request_key", INSERT, user, allowance, "one");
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
    void onlyAnOpenJobHasErrorsForItsNextAttempt() {
        jdbc.sql("UPDATE generation_jobs SET retry_errors = '{}'").update();
        refused("generation_jobs_retry_errors_while_open", "UPDATE generation_jobs SET status = 'SUCCEEDED'");
        refused("generation_jobs_retry_errors_while_open",
                "UPDATE generation_jobs SET status = 'FAILED', error_code = 'X'");
    }

    @Test
    void onlyAQueuedJobWaits() {
        jdbc.sql("UPDATE generation_jobs SET not_before = now()").update();
        refused("generation_jobs_not_before_while_queued", "UPDATE generation_jobs SET status = 'SUCCEEDED'");
    }

    @Test
    void aJobNeedsItsOwnerAndARealResult() {
        refused("generation_jobs_user_fk", INSERT, UUID.randomUUID(), allowance, "two");
        refused("generation_jobs_allowance_fk", INSERT, user, UUID.randomUUID(), "two");
        refused("generation_jobs_result_fk",
                "UPDATE generation_jobs SET status = 'SUCCEEDED', result_version_id = gen_random_uuid()");
    }

    @Test
    void aJobSaysWhoseKeyPaysAndOnlyOursTakesFromAnAllowance() {
        refused("generation_jobs_key_source_known",
                "UPDATE generation_jobs SET key_source = 'THEIRS'");
        refused("generation_jobs_allowance_unless_own", "UPDATE generation_jobs SET key_source = 'OWN'");
        refused("generation_jobs_allowance_unless_own", "UPDATE generation_jobs SET allowance_id = NULL");
        jdbc.sql("UPDATE generation_jobs SET key_source = 'OWN', allowance_id = NULL").update();
        refused("key_source", "INSERT INTO generation_jobs (user_id, model, allowance_id, attempt_cost_max, kind, "
                + "input_json, client_request_key, deadline_at) VALUES (?, 'made-up', ?, 0.5, 'GENERATE', '{}', 'two', "
                + "now())", user, allowance);
        refused("ai_usage_key_source_known", "INSERT INTO ai_usage (user_id, job_id, model, key_source, attempt, cost) "
                + "SELECT user_id, id, model, 'THEIRS', 1, 0.5 FROM generation_jobs");
    }

    /** Taken from no allowance and without an attempt, as nothing was paid for. */
    @Test
    void aCachedPlanCostsNothing() {
        UUID version = version();
        String cached = "UPDATE generation_jobs SET status = 'SUCCEEDED', plan_source = 'CACHED', "
                + "preview_state = 'OPEN', preview_at = now(), preview_expires_at = now(), result_version_id = '"
                + version + "'";
        refused("generation_jobs_allowance_unless_own_or_cached", cached);
        refused("generation_jobs_cached_without_attempts", cached + ", allowance_id = NULL, attempts = 1");
        assertThat(jdbc.sql(cached + ", allowance_id = NULL").update()).isOne();
        refused("generation_jobs_allowance_unless_own_or_cached",
                "UPDATE generation_jobs SET plan_source = 'GENERATED'");
    }

    @Test
    void aPreviewIsWholeAndHoldsItsPlanUntilItIsRejectedOrExpires() {
        UUID version = version();
        UUID enrollment = jdbc.sql("INSERT INTO enrollments (user_id, roadmap_id, version_id, plan_source, "
                        + "starting_level, daily_minutes, health_notice) SELECT r.owner_id, r.id, v.id, 'GENERATED', "
                        + "'BEGINNER', 60, 'n' FROM roadmaps r JOIN roadmap_versions v ON v.roadmap_id = r.id "
                        + "RETURNING id").query(UUID.class).single();
        String open = "UPDATE generation_jobs SET plan_source = 'GENERATED', preview_state = 'OPEN', "
                + "preview_at = now(), preview_expires_at = now()";
        refused("generation_jobs_preview_of_success", open + ", result_version_id = '" + version + "'");
        refused("generation_jobs_preview_has_plan", open + ", status = 'SUCCEEDED'");
        String result = ", status = 'SUCCEEDED', result_version_id = '" + version + "'";
        refused("generation_jobs_preview_is_whole", "UPDATE generation_jobs SET preview_state = 'OPEN'" + result);
        assertThat(jdbc.sql(open + result).update()).isOne();

        for (String part : List.of("plan_source", "preview_at", "preview_expires_at", "preview_state")) {
            refused("generation_jobs_preview_is_whole", "UPDATE generation_jobs SET " + part + " = NULL");
        }
        refused("generation_jobs_plan_source_known", "UPDATE generation_jobs SET plan_source = 'CURATED'");
        refused("generation_jobs_preview_state_known",
                "UPDATE generation_jobs SET preview_state = 'OUTDATED', preview_decided_at = now()");
        refused("generation_jobs_preview_decided", "UPDATE generation_jobs SET preview_decided_at = now()");
        refused("generation_jobs_preview_has_plan", "UPDATE generation_jobs SET result_version_id = NULL");
        for (String gone : List.of("REJECTED", "EXPIRED")) {
            refused("generation_jobs_preview_decided", "UPDATE generation_jobs SET preview_state = '" + gone
                    + "', result_version_id = NULL");
            refused("generation_jobs_preview_has_plan", "UPDATE generation_jobs SET preview_state = '" + gone
                    + "', preview_decided_at = now()");
        }
        String accepted = "UPDATE generation_jobs SET preview_state = 'ACCEPTED', preview_decided_at = now()";
        refused("generation_jobs_enrollment_when_accepted", accepted);
        refused("generation_jobs_enrollment_when_accepted",
                "UPDATE generation_jobs SET enrollment_id = '" + enrollment + "'");
        refused("generation_jobs_enrollment_fk", accepted + ", enrollment_id = gen_random_uuid()");
        assertThat(jdbc.sql(accepted + ", enrollment_id = '" + enrollment + "'").update()).isOne();
        // One enrollment is not the outcome of two jobs.
        refused("generation_jobs_enrollment_key", "INSERT INTO generation_jobs (user_id, model, key_source, "
                + "allowance_id, attempt_cost_max, kind, input_json, client_request_key, deadline_at, status, "
                + "plan_source, preview_state, preview_at, preview_expires_at, preview_decided_at, enrollment_id, "
                + "result_version_id) SELECT user_id, model, key_source, allowance_id, attempt_cost_max, kind, "
                + "input_json, 'two', deadline_at, status, plan_source, preview_state, preview_at, "
                + "preview_expires_at, preview_decided_at, enrollment_id, result_version_id FROM generation_jobs");
    }

    @Test
    void aHiddenRoadmapIsPrivateAndNotMerelyMarkedAsDeleted() {
        version();
        refused("roadmaps_preview_is_private", "UPDATE roadmaps SET preview = true, visibility = 'PUBLIC'");
        refused("roadmaps_preview_is_private", "UPDATE roadmaps SET preview = true, deleted_at = now()");
        assertThat(jdbc.sql("UPDATE roadmaps SET preview = true").update()).isOne();
    }

    private UUID version() {
        return jdbc.sql("WITH r AS (INSERT INTO roadmaps (owner_id, title) VALUES (?, 't') RETURNING id) "
                        + "INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) SELECT id, 1, 'AI' FROM r "
                        + "RETURNING id").param(user).query(UUID.class).single();
    }

    @Test
    void onlyAReviewedResultHasASafetyVersionAndMayBeAboutHealth() {
        refused("generation_jobs_safety_version_of_success", "UPDATE generation_jobs SET safety_version = 's'");
        refused("generation_jobs_health_plan_has_notice", "UPDATE generation_jobs SET health_notice = 'n'");
        refused("generation_jobs_health_plan_has_notice",
                "UPDATE generation_jobs SET status = 'SUCCEEDED', health_related = true");
        refused("generation_jobs_health_plan_has_notice",
                "UPDATE generation_jobs SET status = 'SUCCEEDED', health_notice = 'n'");
        assertThat(jdbc.sql("UPDATE generation_jobs SET health_related = true").update()).as("found").isOne();
        assertThat(jdbc.sql("UPDATE generation_jobs SET status = 'SUCCEEDED', safety_version = 's', "
                + "health_notice = 'n'").update()).isOne();
        refused("generation_jobs_safety_version_of_success",
                "UPDATE generation_jobs SET status = 'FAILED', error_code = 'X', health_notice = NULL");
    }

    @Test
    void anAllowanceIsOnePerUserModelAndMonthAndNeverNegative() {
        refused("ai_allowances_period_key", "INSERT INTO ai_allowances (user_id, model, period_start) "
                + "SELECT user_id, model, period_start FROM ai_allowances");
        refused("ai_allowances_period_is_a_month", "UPDATE ai_allowances SET period_start = '2026-03-02'");
        refused("ai_allowances_reserved_not_negative", "UPDATE ai_allowances SET reserved = -1");
        refused("ai_allowances_used_not_negative", "UPDATE ai_allowances SET used = -1");
        refused("ai_allowances_user_fk", "UPDATE ai_allowances SET user_id = gen_random_uuid()");
        jdbc.sql("DELETE FROM generation_jobs").update();
        // Account deletion has to remove it, rather than forget it.
        refused("ai_allowances_user_fk", "DELETE FROM users");
    }

    @Test
    void anAttemptHasOneUsageRowThatSaysHowItEndedAndOnlyExactCostsHaveTokens() {
        refused("generation_jobs_attempt_cost_not_negative", "UPDATE generation_jobs SET attempt_cost_max = -1");
        String insert = "INSERT INTO ai_usage (user_id, job_id, model, key_source, attempt, cost) "
                + "SELECT user_id, id, model, key_source, 1, 0.5 FROM generation_jobs";
        jdbc.sql(insert).update();

        refused("ai_usage_attempt_key", insert);
        refused("ai_usage_attempt_positive", "UPDATE ai_usage SET attempt = 0");
        refused("ai_usage_tokens_not_negative", "UPDATE ai_usage SET tokens_in = -1, tokens_out = 1");
        refused("ai_usage_tokens_together", "UPDATE ai_usage SET tokens_in = 1");
        refused("ai_usage_cost_not_negative", "UPDATE ai_usage SET cost = -1");
        refused("ai_usage_exact_has_tokens", "UPDATE ai_usage SET estimated = false");
        refused("ai_usage_outcome_known", "UPDATE ai_usage SET outcome = 'OTHER', ended_at = now()");
        refused("ai_usage_ended_unless_running", "UPDATE ai_usage SET outcome = 'FAILED'");
        refused("ai_usage_ended_unless_running", "UPDATE ai_usage SET ended_at = now()");
        refused("ai_usage_user_fk", "UPDATE ai_usage SET user_id = gen_random_uuid()");
        // What was spent must not disappear with a job, so a job with a usage row cannot be deleted.
        refused("ai_usage_job_fk", "DELETE FROM generation_jobs");
    }

    private void refused(String constraint, String sql, Object... params) {
        assertThatThrownBy(() -> jdbc.sql(sql).params(params).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }
}
