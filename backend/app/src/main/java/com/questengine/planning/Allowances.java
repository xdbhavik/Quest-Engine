package com.questengine.planning;

import com.questengine.shared.error.ApiException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * How many jobs each user may still have this month with each model. One unit is one successful job. It is reserved when
 * the job is created. Months are UTC calendar months on the database clock.
 *
 * <p>An allowance is locked after the job it belongs to, never before.
 */
@Repository
class Allowances {

    private final JdbcClient jdbc;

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
