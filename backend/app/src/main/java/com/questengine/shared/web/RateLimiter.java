package com.questengine.shared.web;

import com.questengine.shared.config.QuestEngineProperties.Limit;
import com.questengine.shared.config.QuestEngineProperties.Policy;
import com.questengine.shared.error.ApiException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Fixed-window rate limits, counted in PostgreSQL so that they hold across instances. Call it before doing any costly
 * work.
 */
@Component
public class RateLimiter {

    /** How often a check also removes expired rows, so there is no scheduled job to run. */
    static final int CLEANUP_EVERY = 100;

    private static final Pattern IPV6_LITERAL = Pattern.compile("[0-9A-Fa-f.]*:[0-9A-Fa-f:.]*(%.*)?");

    // One statement, on the database clock. The row lock makes simultaneous requests count one after another.
    private static final String COUNT = """
            INSERT INTO rate_limit_counters AS c (bucket, requests, window_ends_at)
            VALUES (:bucket, 1, now() + make_interval(secs => :seconds))
            ON CONFLICT (bucket) DO UPDATE SET
                requests = CASE WHEN c.window_ends_at <= now() THEN 1 ELSE c.requests + 1 END,
                window_ends_at = CASE WHEN c.window_ends_at <= now() THEN excluded.window_ends_at
                                      ELSE c.window_ends_at END,
                updated_at = now()
            RETURNING requests, ceil(extract(epoch FROM window_ends_at - now())) AS seconds_left
            """;

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    private final JdbcClient jdbc;
    private final TransactionTemplate ownTransaction;
    private final AtomicLong checks = new AtomicLong();

    RateLimiter(JdbcClient jdbc, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.ownTransaction = new TransactionTemplate(transactions);
        // The count must stand even if the caller's transaction rolls back.
        this.ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Counts one request against the client address and then against a user who has proved who they are, and refuses it
     * with 429 once either limit is passed. A request refused for its address is not counted against the user.
     *
     * <p>Counting commits in its own transaction. A caller that is already in a transaction therefore needs a second
     * connection from the pool while this runs.
     *
     * @param group         the endpoint group, such as {@code logout}
     * @param clientAddress the address of the caller, as the trusted proxy reports it
     * @param userKey       who the request is from, such as a user ID. Only its hash is stored.
     */
    public void check(String group, Policy policy, String clientAddress, String userKey) {
        countAddress(group, policy, clientAddress);
        count(group + ":user:" + sha256(userKey), policy.perUser());
    }

    /**
     * As {@link #check}, but counts the user first, so that a request refused for the user is not counted against the
     * address. For a limit where one address can be many people, whom one of them must not be able to shut out.
     */
    public void checkUserFirst(String group, Policy policy, String clientAddress, String userKey) {
        count(group + ":user:" + sha256(userKey), policy.perUser());
        countAddress(group, policy, clientAddress);
    }

    /**
     * For a request that names a user without proving it, such as sign-in. Anyone can send one in someone else's name,
     * so the policy's per-user limit counts the name together with the client address, and a stranger cannot use it up
     * for the real user. A looser limit counts the name from all addresses. A request refused by one limit is not
     * counted against the ones after it.
     *
     * <p>Needs a second pool connection inside a transaction, as {@link #check} does.
     *
     * @param perNameAnywhere the limit on the name alone
     * @param name            the submitted name, such as an email. Only its hash is stored.
     */
    public void checkClaimed(String group, Policy policy, Limit perNameAnywhere, String clientAddress, String name) {
        String address = countAddress(group, policy, clientAddress);
        count(group + ":user-ip:" + sha256(name + "\n" + address), policy.perUser());
        count(group + ":user:" + sha256(name), perNameAnywhere);
    }

    /** Returns the key the address was counted under. */
    private String countAddress(String group, Policy policy, String clientAddress) {
        if (checks.incrementAndGet() % CLEANUP_EVERY == 0) {
            removeExpired();
        }
        String address = addressKey(clientAddress);
        count(group + ":ip:" + address, policy.perIp());
        return address;
    }

    /**
     * Commits before counting starts. Joined to a caller's transaction, a deleted bucket would stay locked while the
     * count, on another connection, waited for it forever. Rows another request holds are left for next time.
     */
    private void removeExpired() {
        try {
            ownTransaction.executeWithoutResult(status -> jdbc.sql("""
                    DELETE FROM rate_limit_counters WHERE id IN (
                        SELECT id FROM rate_limit_counters WHERE window_ends_at <= now() FOR UPDATE SKIP LOCKED)
                    """).update());
        } catch (DataAccessException | TransactionException ex) {
            // Housekeeping only. The request is still counted.
            log.warn("Could not remove expired rate limit rows", ex);
        }
    }

    private void count(String bucket, Limit limit) {
        Count count = ownTransaction.execute(status -> jdbc.sql(COUNT)
                .param("bucket", bucket)
                .param("seconds", limit.window().toSeconds())
                .query((row, n) -> new Count(row.getInt("requests"), row.getLong("seconds_left")))
                .single());
        if (count.requests() > limit.requests()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS",
                    "Too many requests. Try again later.",
                    Map.of("retryAfterSeconds", Math.max(1, count.secondsLeft())));
        }
    }

    /** An IPv6 client usually holds a whole /64, so the whole block shares one limit. */
    static String addressKey(String address) {
        if (IPV6_LITERAL.matcher(address).matches()) {
            try {
                // A literal is parsed, never looked up.
                byte[] bytes = InetAddress.getByName(address).getAddress();
                if (bytes.length == 16) {
                    return HexFormat.of().formatHex(bytes, 0, 8) + "/64";
                }
                return InetAddress.getByAddress(bytes).getHostAddress();
            } catch (UnknownHostException ex) {
                // Not a real address after all, so it is counted as written.
            }
        }
        return address.length() > 64 ? address.substring(0, 64) : address;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private record Count(int requests, long secondsLeft) {
    }
}
