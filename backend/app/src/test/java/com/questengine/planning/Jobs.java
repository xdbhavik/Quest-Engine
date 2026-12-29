package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Accounts and rows for the job tests. */
final class Jobs {

    private Jobs() {
    }

    static void clear(JdbcClient jdbc) {
        clearJobs(jdbc);
        jdbc.sql("DELETE FROM ai_allowances").update();
        jdbc.sql("DELETE FROM users").update();
    }

    static void clearJobs(JdbcClient jdbc) {
        jdbc.sql("DELETE FROM ai_usage").update();
        jdbc.sql("DELETE FROM generation_jobs").update();
    }

    static UUID user(JdbcClient jdbc, String name) {
        return jdbc.sql("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                        + "VALUES (?, ?, '{noop}x', 'UTC', 60) RETURNING id")
                .params(name + "@example.com", name)
                .query(UUID.class).single();
    }

    /** This month's allowance of a user, with as many units reserved as said, for jobs a test writes itself. */
    static UUID allowance(JdbcClient jdbc, UUID user, int reserved) {
        return jdbc.sql("INSERT INTO ai_allowances (user_id, model, period_start, reserved) "
                        + "VALUES (?, 'made-up', date_trunc('month', now() AT TIME ZONE 'UTC'), ?) "
                        + "ON CONFLICT (user_id, model, period_start) "
                        + "DO UPDATE SET reserved = ai_allowances.reserved + excluded.reserved RETURNING id")
                .params(user, reserved)
                .query(UUID.class).single();
    }

    /** Every counter is what the jobs say it is: open jobs are reserved and successful ones used. */
    static void assertCountersMatchJobs(JdbcClient jdbc) {
        assertThat(jdbc.sql("""
                        SELECT a.id FROM ai_allowances a
                        WHERE a.reserved <> (SELECT count(*) FROM generation_jobs j
                                             WHERE j.allowance_id = a.id AND j.status IN ('QUEUED', 'RUNNING'))
                           OR a.used <> (SELECT count(*) FROM generation_jobs j
                                         WHERE j.allowance_id = a.id AND j.status = 'SUCCEEDED')
                        """).query(UUID.class).list()).as("allowances that differ from their jobs").isEmpty();
    }

    static JsonNode input(String json) {
        try {
            return new ObjectMapper().readTree(json);
        } catch (java.io.IOException ex) {
            throw new IllegalArgumentException(ex);
        }
    }
}
