package com.questengine.planning;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.error.ApiException;
import java.math.BigDecimal;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The most that all users' jobs together may cost us in one UTC day (project plan, section 15). Jobs that users' own keys
 * pay for do not count.
 */
@Component
class SpendLimit {

    /** Any fixed number that no other advisory lock uses. */
    private static final long LOCK = 2_303_004L;

    private static final Logger log = LoggerFactory.getLogger(SpendLimit.class);

    private final JdbcClient jdbc;
    private final BigDecimal limit;
    private final int maxAttempts;

    SpendLimit(JdbcClient jdbc, QuestEngineProperties properties) {
        this.jdbc = jdbc;
        this.limit = properties.ai().dailySpendLimit();
        this.maxAttempts = properties.jobs().maxAttempts();
    }

    /**
     * Refuses the job just written by this transaction if the day's limit would not cover it. What counts is the cost of
     * the attempts begun today, at their most until their tokens are known, and the most that every open job may still
     * cost in the attempts it has left, whichever day it is from.
     *
     * <p>Call it as the last step: until the transaction ends, every other new job waits for it.
     *
     * @throws ApiException a 503 if the limit is reached. The transaction must then roll back.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void check() {
        // Otherwise two requests, neither of which sees the other's job, could both take what is left.
        jdbc.sql("SELECT 1 FROM (SELECT pg_advisory_xact_lock(?)) AS locked").param(LOCK).query(Integer.class)
                .single();
        // A statement of its own, so it sees what the last holder committed. One statement for both sums, as a claim
        // moves money from one to the other.
        BigDecimal committed = jdbc.sql("""
                        SELECT (SELECT coalesce(sum(cost), 0) FROM ai_usage
                                WHERE key_source = 'OURS' AND created_at >= date_trunc('day', now() AT TIME ZONE 'UTC') AT TIME ZONE 'UTC')
                             + (SELECT coalesce(sum(attempt_cost_max * greatest(:max - attempts, 0)), 0)
                                FROM generation_jobs
                                WHERE key_source = 'OURS' AND status IN ('QUEUED', 'RUNNING'))
                        """)
                .param("max", maxAttempts)
                .query(BigDecimal.class)
                .single();
        if (committed.compareTo(limit) > 0) {
            log.warn("Refused a job: with it, today's model calls could cost {} of a limit of {} US dollars", committed,
                    limit);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "GENERATION_UNAVAILABLE",
                    "New plans cannot be generated right now. Try again later.", Map.of());
        }
    }
}
