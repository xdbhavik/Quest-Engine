package com.questengine.planning;

import com.questengine.shared.error.ApiException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * How many jobs each user may still have this month with each model. One unit is one successful job. It is reserved when
 * the job is created, used up when the job succeeds and given back when it fails. Months are UTC calendar months on the database clock.
 *
 * <p>An allowance is locked after the job it belongs to, never before.
 */
@Repository
class Allowances {

    private final JdbcClient jdbc;

    /** What is reserved and used this month, and when the next month begins. */
    record Balance(int reserved, int used, Instant resetsAt) {
    }

    Allowances(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The user's allowance for this month, made if this is the first use of it. */
    @Transactional(propagation = Propagation.MANDATORY)
    UUID current(UUID userId, String model) {
        jdbc.sql("""
                        INSERT INTO ai_allowances (user_id, model, period_start)
                        VALUES (:user, :model, date_trunc('month', now() AT TIME ZONE 'UTC'))
                        ON CONFLICT (user_id, model, period_start) DO NOTHING
                        """)
                .param("user", userId)
                .param("model", model)
                .update();
        // A statement of its own, so it sees the row that a simultaneous request has just committed.
        return jdbc.sql("""
                        SELECT id FROM ai_allowances
                        WHERE user_id = :user AND model = :model
                          AND period_start = date_trunc('month', now() AT TIME ZONE 'UTC')
                        """)
                .param("user", userId)
                .param("model", model)
                .query(UUID.class)
                .single();
    }

    /**
     * Reserves one unit for a job made in the same transaction.
     *
     * @throws ApiException a 429 if the limit is reached. The transaction must then roll back.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void reserve(UUID allowance, int limit) {
        // The row lock makes simultaneous requests count one after another.
        boolean reserved = jdbc.sql("""
                        UPDATE ai_allowances SET reserved = reserved + 1, updated_at = now()
                        WHERE id = :id AND reserved + used < :limit
                        """)
                .param("id", allowance)
                .param("limit", limit)
                .update() == 1;
        if (!reserved) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "ALLOWANCE_EXHAUSTED",
                    "You have used all your generated plans for this month.",
                    Map.of("resetsAt", resetsAt(allowance).toString()));
        }
    }

    /**
     * Settles jobs that have just become final, in the transaction that made them so. A job becomes final once, so its
     * unit is settled once. Jobs that are queued again keep theirs and are passed over.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void settle(List<JobStore.Moved> moved) {
        // Always in the order of the IDs, so that two settlements cannot each wait for the other.
        SortedMap<UUID, List<JobStore.Moved>> ended = moved.stream().filter(job -> job.status().isFinished())
                .collect(Collectors.groupingBy(JobStore.Moved::allowance, TreeMap::new, Collectors.toList()));
        ended.forEach((allowance, jobs) -> jdbc.sql("""
                        UPDATE ai_allowances
                        SET reserved = reserved - :ended, used = used + :succeeded, updated_at = now()
                        WHERE id = :id
                        """)
                .param("ended", jobs.size())
                .param("succeeded", jobs.stream().filter(job -> job.status() == JobStatus.SUCCEEDED).count())
                .param("id", allowance)
                .update());
    }

    /** Reads only: a user who has asked for nothing this month has no row, and none is made. */
    Balance balance(UUID userId, String model) {
        return jdbc.sql("""
                        SELECT coalesce(a.reserved, 0) AS reserved, coalesce(a.used, 0) AS used,
                               (month.start + interval '1 month') AT TIME ZONE 'UTC' AS resets_at
                        FROM (SELECT date_trunc('month', now() AT TIME ZONE 'UTC') AS start) month
                        LEFT JOIN ai_allowances a
                            ON a.user_id = :user AND a.model = :model AND a.period_start = month.start
                        """)
                .param("user", userId)
                .param("model", model)
                .query((row, number) -> new Balance(row.getInt("reserved"), row.getInt("used"),
                        row.getTimestamp("resets_at").toInstant()))
                .single();
    }

    private Instant resetsAt(UUID allowance) {
        return jdbc.sql("""
                        SELECT (period_start + interval '1 month') AT TIME ZONE 'UTC' AS resets_at
                        FROM ai_allowances WHERE id = ?
                        """)
                .param(allowance)
                .query((row, number) -> row.getTimestamp("resets_at").toInstant())
                .single();
    }
}
