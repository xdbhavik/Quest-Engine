package com.questengine.identity;

import com.questengine.shared.error.ApiException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Who accepted which version of the policy, and when (task 2.2.8). Accepting it turns nothing on. */
@Component
class PolicyAcceptances {

    /** @param accepted whether the user has accepted this version, the one in force */
    record Status(int version, boolean accepted) {
    }

    private final PolicyFiles policy;
    private final JdbcClient jdbc;

    PolicyAcceptances(PolicyFiles policy, JdbcClient jdbc) {
        this.policy = policy;
        this.jdbc = jdbc;
    }

    /**
     * For a new account: the version named must be the one in force, and none may be named while there is none.
     *
     * @param version what the user accepted, null for nothing
     * @throws ApiException a 400 if there is a policy and none was accepted, a 409 if it was another version
     */
    void requireCurrent(Integer version) {
        Integer current = policy.current().map(PolicyText::version).orElse(null);
        if (version == null && current != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Some fields are not valid.",
                    Map.of("fields", List.of(Map.of("field", "acceptedPolicyVersion",
                            "message", "must be the version of the privacy policy that you accept"))));
        }
        if (!Objects.equals(version, current)) {
            throw new ApiException(HttpStatus.CONFLICT, "POLICY_CHANGED",
                    "The privacy policy has changed. Read it again before you accept it.", Map.of());
        }
    }

    /**
     * Accepting a version again keeps the time it was first accepted. Joins the caller's transaction, which must hold
     * the lock on the user row. The time is now, not when that transaction began: it may have waited for the lock, and
     * work asked for before the acceptance must stay private.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void record(UUID userId, int version) {
        jdbc.sql("INSERT INTO policy_acceptances (user_id, version, accepted_at) "
                + "VALUES (?, ?, clock_timestamp()) "
                + "ON CONFLICT (user_id, version) DO NOTHING")
                .params(userId, version)
                .update();
    }

    /** When the user accepted the policy in force. Empty if they have not, or there is none. */
    Optional<Instant> currentAcceptedAt(UUID userId) {
        return policy.current().flatMap(current -> jdbc.sql(
                "SELECT accepted_at FROM policy_acceptances WHERE user_id = ? AND version = ?")
                .params(userId, current.version())
                .query(Timestamp.class)
                .optional()
                .map(Timestamp::toInstant));
    }

    /** Null while there is no policy in force. */
    Status status(UUID userId) {
        return policy.current()
                .map(current -> new Status(current.version(), jdbc.sql(
                        "SELECT EXISTS (SELECT 1 FROM policy_acceptances WHERE user_id = ? AND version = ?)")
                        .params(userId, current.version())
                        .query(Boolean.class)
                        .single()))
                .orElse(null);
    }
}
