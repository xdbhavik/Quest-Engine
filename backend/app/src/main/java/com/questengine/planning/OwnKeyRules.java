package com.questengine.planning;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.error.ApiException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a job that the user's own key pays for must meet (task 2.4b.4). Our allowance and spend limit do not hold it
 * back, so these limits keep a mistake, such as a client that asks again and again, from spending the user's money.
 */
@Component
class OwnKeyRules {

    private final JdbcClient jdbc;
    private final OwnKeyStore keys;
    private final SupportedModels supported;
    private final QuestEngineProperties.OwnKeys limits;

    OwnKeyRules(JdbcClient jdbc, OwnKeyStore keys, SupportedModels supported, QuestEngineProperties properties) {
        this.jdbc = jdbc;
        this.keys = keys;
        this.supported = supported;
        this.limits = properties.ownKeys();
    }

    /** @throws ApiException a 409 {@code OWN_KEY_MISSING} if the user has saved no key for the model's provider */
    void requireSaved(UUID user, String model) {
        if (!keys.has(user, supported.providerOf(model))) {
            throw new ApiException(HttpStatus.CONFLICT, "OWN_KEY_MISSING",
                    "Save a key for this provider first.", Map.of());
        }
    }

    private record Counts(int open, int today, Instant resetsAt) {
    }

    /**
     * Counts the user's jobs, the one just written by this transaction among them, which must have locked the user's row
     * first: otherwise two requests, neither of which sees the other's job, could both pass. The day's count is for the
     * provider and not for the key, so replacing the key does not start it again. Jobs that failed count, since they may
     * have cost something. Plans from the shared cache do not: no key was used for them.
     *
     * @throws ApiException a 409 {@code OWN_KEY_BUSY} or a 429 {@code OWN_KEY_DAY_LIMIT}. The transaction must then roll
     *     back
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void requireWithinLimits(UUID user, String model) {
        Counts counts = jdbc.sql("""
                        SELECT count(*) FILTER (WHERE j.status IN ('QUEUED', 'RUNNING')) AS open,
                               count(*) FILTER (WHERE j.created_at >= day.start AND starts_with(j.model, :provider))
                                   AS today,
                               day.start + interval '1 day' AS resets_at
                        FROM (SELECT date_trunc('day', now() AT TIME ZONE 'UTC') AT TIME ZONE 'UTC' AS start) day
                        LEFT JOIN generation_jobs j ON j.user_id = :user AND j.key_source = 'OWN'
                            AND j.plan_source IS DISTINCT FROM 'CACHED'
                            AND (j.created_at >= day.start OR j.status IN ('QUEUED', 'RUNNING'))
                        GROUP BY day.start
                        """)
                .param("provider", supported.providerOf(model).id() + "/")
                .param("user", user)
                .query((row, number) -> new Counts(row.getInt("open"), row.getInt("today"),
                        row.getTimestamp("resets_at").toInstant()))
                .single();
        if (counts.open() > limits.openJobs()) {
            throw new ApiException(HttpStatus.CONFLICT, "OWN_KEY_BUSY",
                    "A plan is already being made with your own key. Wait until it is done.", Map.of());
        }
        if (counts.today() > limits.plansPerDay()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OWN_KEY_DAY_LIMIT",
                    "You have reached the number of plans a day with your own key for this provider.",
                    Map.of("resetsAt", counts.resetsAt().toString()));
        }
    }
}
