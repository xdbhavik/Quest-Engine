package com.questengine.planning;

import java.math.BigDecimal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What each attempt at a job used and cost, failed ones included (project plan, section 7). {@link JobStore} opens and
 * closes the rows in the transactions that move the job, after locking it and before the allowance.
 */
@Repository
class AiUsage {

    private static final Logger log = LoggerFactory.getLogger(AiUsage.class);

    private final JdbcClient jdbc;
    private final AiModels models;

    AiUsage(JdbcClient jdbc, AiModels models) {
        this.jdbc = jdbc;
        this.models = models;
    }

    /** Opens the row of an attempt that was just claimed, at the most it may cost. */
    @Transactional(propagation = Propagation.MANDATORY)
    void begin(UUID job) {
        jdbc.sql("""
                        INSERT INTO ai_usage (user_id, job_id, model, key_source, attempt, cost)
                        SELECT user_id, id, model, key_source, attempts, attempt_cost_max FROM generation_jobs WHERE id = ?
                        """)
                .param(job)
                .update();
    }

    /** Removes the row of an attempt that was claimed and never began, so that its number can be used again. */
    @Transactional(propagation = Propagation.MANDATORY)
    void cancel(UUID job) {
        jdbc.sql("DELETE FROM ai_usage WHERE job_id = ? AND outcome = 'RUNNING'").param(job).update();
    }

    /** Closes the open row of a job, if it has one. A job that was only queued has none. */
    @Transactional(propagation = Propagation.MANDATORY)
    void end(UUID job, AttemptOutcome outcome) {
        jdbc.sql("""
                        UPDATE ai_usage SET outcome = :outcome, ended_at = now(), updated_at = now()
                        WHERE job_id = :job AND outcome = 'RUNNING'
                        """)
                .param("outcome", outcome.name())
                .param("job", job)
                .update();
    }

    /**
     * Records the tokens that the model says all calls of this attempt used. {@link ModelCalls} calls it before the
     * attempt's outcome is recorded and outside any transaction, with zeros if there was no call at all or the provider
     * turned it away unheard, and not at all if the tokens of any call are unknown. It counts
     * also when the job has meanwhile been taken away, since the money is spent. Only the first report of an attempt
     * counts.
     *
     * <p>It never throws, as a paid answer must not be lost over its bookkeeping. If the tokens cannot be recorded, the
     * attempt stays at the most it may cost.
     */
    void report(Job job, int tokensIn, int tokensOut) {
        if (tokensIn < 0 || tokensOut < 0) {
            log.error("The model reported fewer than zero tokens for attempt {} at job {}", job.attempts(), job.id());
            return;
        }
        BigDecimal cost = models.cost(job.model(), tokensIn, tokensOut).orElse(null);
        if (cost == null) {
            log.error("Model {} has no price, so attempt {} at job {} stays estimated", job.model(), job.attempts(),
                    job.id());
        }
        try {
            boolean recorded = jdbc.sql("""
                            UPDATE ai_usage
                            SET tokens_in = :in, tokens_out = :out, cost = coalesce(CAST(:cost AS numeric), cost),
                                estimated = CAST(:cost AS numeric) IS NULL, updated_at = now()
                            WHERE job_id = :job AND attempt = :attempt AND tokens_in IS NULL
                            """)
                    .param("in", tokensIn)
                    .param("out", tokensOut)
                    .param("cost", cost)
                    .param("job", job.id())
                    .param("attempt", job.attempts())
                    .update() == 1;
            if (!recorded) {
                log.warn("The tokens of attempt {} at job {} were already recorded", job.attempts(), job.id());
            }
        } catch (DataAccessException ex) {
            log.error("Could not record the tokens of attempt {} at job {}: {}", job.attempts(), job.id(),
                    ex.getClass().getName());
        }
    }
}
