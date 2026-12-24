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
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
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
     * Counts one request against the client address and then against the user, and refuses it with 429 once either
     * limit is passed. A request refused for its address is not counted against the user.
     *
     * @param group         the endpoint group, such as {@code auth}
     * @param clientAddress the address of the caller, as the trusted proxy reports it
     * @param userKey       who the request is about, such as a user ID or a submitted email. Only its hash is stored.
     */
    public void check(String group, Policy policy, String clientAddress, String userKey) {
        if (checks.incrementAndGet() % CLEANUP_EVERY == 0) {
            jdbc.sql("DELETE FROM rate_limit_counters WHERE window_ends_at <= now()").update();
        }
        count(group + ":ip:" + addressKey(clientAddress), policy.perIp());
        count(group + ":user:" + sha256(userKey), policy.perUser());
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
