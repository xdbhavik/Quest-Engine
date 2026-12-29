package com.questengine.identity;

import com.questengine.shared.error.ApiException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Whether a user lets generated plans be shared (tasks 2.2.6 and 2.2.9). It takes the user's own choice and their
 * acceptance of the policy in force; either alone shares nothing. Every method locks the user row, which is the first
 * lock to take, so a change of mind and a plan being shared take turns.
 */
@Component
public class SharingConsent {

    private final JdbcClient jdbc;
    private final PolicyAcceptances policy;

    SharingConsent(JdbcClient jdbc, PolicyAcceptances policy) {
        this.jdbc = jdbc;
        this.policy = policy;
    }

    /**
     * Turns sharing on. If it is on already, it stays on since the time it was.
     *
     * @throws ApiException a 409 unless the user has accepted the policy in force
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void give(UUID userId) {
        lock(userId);
        PolicyAcceptances.Status status = policy.status(userId);
        if (status == null || !status.accepted()) {
            throw new ApiException(HttpStatus.CONFLICT, "POLICY_NOT_ACCEPTED",
                    "Plans can be shared only after you accept the current privacy policy.", Map.of());
        }
        // The time now, not when this transaction began: it may have waited for one that turned sharing off, and work
        // asked for before that must stay private.
        jdbc.sql("UPDATE users SET cache_sharing_since = clock_timestamp(), updated_at = now() "
                + "WHERE id = ? AND cache_sharing_since IS NULL")
                .param(userId)
                .update();
    }

    /** Turns sharing off, with or without a policy. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void withdraw(UUID userId) {
        lock(userId);
        jdbc.sql("UPDATE users SET cache_sharing_since = NULL, updated_at = now() "
                + "WHERE id = ? AND cache_sharing_since IS NOT NULL")
                .param(userId)
                .update();
    }

    /**
     * Since when the user has shared plans under the policy in force. Only what was asked for after that may be shared.
     * Empty if the user does not share, sharing is paused until a new policy is accepted, there is no policy, or the
     * account is gone.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Instant> since(UUID userId) {
        Optional<Instant> chosen = jdbc.sql("SELECT cache_sharing_since FROM users WHERE id = ? FOR UPDATE")
                .param(userId)
                .query((row, n) -> Optional.ofNullable(row.getTimestamp(1)).map(Timestamp::toInstant))
                .optional()
                .flatMap(since -> since);
        return chosen.flatMap(since -> policy.currentAcceptedAt(userId)
                .map(accepted -> accepted.isAfter(since) ? accepted : since));
    }

    private void lock(UUID userId) {
        jdbc.sql("SELECT id FROM users WHERE id = ? FOR UPDATE")
                .param(userId)
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new AuthenticationCredentialsNotFoundException("The account no longer exists"));
    }
}
