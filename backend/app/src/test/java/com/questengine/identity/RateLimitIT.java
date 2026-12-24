package com.questengine.identity;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.error.ApiException;
import com.questengine.shared.web.RateLimiter;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The limits in application.yml, each a minute: 10 for each address, 5 for one email from one address, and 50 for one
 * email from all addresses.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@Import(PostgresContainer.class)
class RateLimitIT {

    private static final String PASSWORD = "correct horse battery";

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private RateLimiter limiter;
    @Autowired
    private QuestEngineProperties properties;
    @Autowired
    private PlatformTransactionManager transactions;
    @MockitoSpyBean
    private PasswordEncoder passwords;

    @BeforeEach
    void clear() {
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("DELETE FROM spring_session").update();
    }

    @Test
    void oneAddressIsLimitedAcrossManyEmails() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(login("user" + i + "@example.com", "203.0.113.1").statusCode()).isEqualTo(401);
        }
        clearInvocations(passwords);

        JsonNode error = assertError(login("user10@example.com", "203.0.113.1"), 429, "TOO_MANY_REQUESTS");

        assertThat(error.at("/details/retryAfterSeconds").asInt()).isBetween(1, 60);
        // Refused before any hashing.
        verify(passwords, never()).matches(any(), any());
        assertThat(login("user10@example.com", "203.0.113.2").statusCode()).isEqualTo(401);
    }

    @Test
    void oneAddressHammeringAnEmailDoesNotLockItsOwnerOut() throws Exception {
        register("ann@example.com", "203.0.113.100");
        for (int i = 0; i < 5; i++) {
            assertThat(login("ann@example.com", "203.0.113.66").statusCode()).isEqualTo(401);
        }
        assertError(login(" ANN@example.com ", "203.0.113.66"), 429, "TOO_MANY_REQUESTS");
        // Even the right password waits, or a guesser would learn when it had found it.
        assertError(signInAs("ann@example.com", "203.0.113.66"), 429, "TOO_MANY_REQUESTS");

        assertThat(signInAs("ann@example.com", "203.0.113.7").statusCode()).isEqualTo(200);
        assertThat(login("bob@example.com", "203.0.113.66").statusCode()).isEqualTo(401);
    }

    @Test
    void oneEmailIsStillLimitedAcrossManyAddresses() throws Exception {
        register("ann@example.com", "203.0.113.100");
        // With the registration, this makes 50 for the email, at most 5 from each address.
        for (int i = 0; i < 49; i++) {
            assertThat(login("ann@example.com", "203.0.113." + (1 + i / 5)).statusCode()).isEqualTo(401);
        }

        assertError(login("ann@example.com", "203.0.113.200"), 429, "TOO_MANY_REQUESTS");
        assertThat(login("bob@example.com", "203.0.113.200").statusCode()).isEqualTo(401);
    }

    @Test
    void aRefusedRequestDoesNotCountAgainstLaterLimits() throws Exception {
        for (int i = 0; i < 15; i++) {
            login("ann@example.com", "203.0.113.1");
        }

        assertThat(counted("auth:ip:")).isEqualTo(15);
        // Only the ten the address limit let through, and of those only the five this limit let through.
        assertThat(counted("auth:user-ip:")).isEqualTo(10);
        assertThat(counted("auth:user:")).isEqualTo(5);
    }

    @Test
    void anUnknownEmailIsLimitedLikeAKnownOne() throws Exception {
        register("ann@example.com", "203.0.113.100");
        for (int i = 0; i < 5; i++) {
            login("ann@example.com", "203.0.113.1");
            login("nobody@example.com", "203.0.113.2");
        }

        JsonNode known = assertError(login("ann@example.com", "203.0.113.1"), 429, "TOO_MANY_REQUESTS");
        JsonNode unknown = assertError(login("nobody@example.com", "203.0.113.2"), 429, "TOO_MANY_REQUESTS");

        assertThat(unknown.get("message")).isEqualTo(known.get("message"));
    }

    @Test
    void registrationIsLimited() throws Exception {
        for (int i = 0; i < 10; i++) {
            register("user" + i + "@example.com", "203.0.113.1");
        }
        clearInvocations(passwords);

        assertError(post("/api/auth/register", registration("user10@example.com"), "203.0.113.1"),
                429, "TOO_MANY_REQUESTS");

        verify(passwords, never()).encode(any());
        assertThat(jdbc.sql("SELECT count(*) FROM users").query(Integer.class).single()).isEqualTo(10);
    }

    @Test
    void logoutStillWorksWhenTheSignInLimitIsUsedUp() throws Exception {
        register("ann@example.com", "203.0.113.100");
        ApiClient client = signedIn("203.0.113.9");
        for (int i = 0; i < 10; i++) {
            login("user" + i + "@example.com", "203.0.113.9");
        }
        assertError(login("late@example.com", "203.0.113.9"), 429, "TOO_MANY_REQUESTS");

        assertThat(logout(client, "203.0.113.9").statusCode()).isEqualTo(204);

        assertThat(sessionCount()).isZero();
    }

    @Test
    void logoutHasItsOwnLimit() throws Exception {
        register("ann@example.com", "203.0.113.100");
        for (int i = 1; i <= 5; i++) {
            assertThat(logout(signedIn("203.0.113." + i), "203.0.113.50").statusCode()).isEqualTo(204);
        }
        ApiClient client = signedIn("203.0.113.6");

        assertError(logout(client, "203.0.113.50"), 429, "TOO_MANY_REQUESTS");

        assertThat(sessionCount()).isEqualTo(1);
    }

    @Test
    void logoutIsLimitedForOneAddressAcrossManyUsers() throws Exception {
        List<ApiClient> clients = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            String email = "user" + i + "@example.com";
            register(email, "203.0.113." + i);
            ApiClient client = new ApiClient(port);
            assertThat(client.post("/api/auth/login", Map.of("email", email, "password", PASSWORD),
                    Map.of("X-Forwarded-For", "203.0.113." + i)).statusCode()).isEqualTo(200);
            clients.add(client);
        }
        for (ApiClient client : clients.subList(0, 10)) {
            assertThat(logout(client, "203.0.113.50").statusCode()).isEqualTo(204);
        }

        assertError(logout(clients.get(10), "203.0.113.50"), 429, "TOO_MANY_REQUESTS");

        assertThat(sessionCount()).isEqualTo(1);
    }

    @Test
    void theLimitResetsAfterTheWindow() throws Exception {
        for (int i = 0; i < 6; i++) {
            login("ann@example.com", "203.0.113.1");
        }
        assertError(login("ann@example.com", "203.0.113.1"), 429, "TOO_MANY_REQUESTS");

        jdbc.sql("UPDATE rate_limit_counters SET window_ends_at = now() - interval '1 second'").update();

        assertThat(login("ann@example.com", "203.0.113.1").statusCode()).isEqualTo(401);
        assertThat(jdbc.sql("SELECT max(requests) FROM rate_limit_counters").query(Integer.class).single())
                .isEqualTo(1);
    }

    @Test
    void refusedRequestsDoNotExtendTheWindow() {
        for (int i = 0; i < 5; i++) {
            check("203.0.113.1", "ann");
        }
        String end = "SELECT max(window_ends_at)::text FROM rate_limit_counters WHERE bucket LIKE 'auth:user-ip:%'";
        String before = jdbc.sql(end).query(String.class).single();

        assertThat(allowed("203.0.113.1", "ann")).isFalse();

        assertThat(jdbc.sql(end).query(String.class).single()).isEqualTo(before);
    }

    @Test
    void simultaneousRequestsAllowExactlyTheLimit() throws Exception {
        List<Callable<Boolean>> calls = IntStream.range(0, 40)
                .<Callable<Boolean>>mapToObj(i -> () -> allowed("203.0.113.1", "user" + i))
                .toList();
        try (var executor = Executors.newFixedThreadPool(8)) {
            assertThat(executor.invokeAll(calls)).map(future -> future.get()).filteredOn(Boolean::booleanValue)
                    .hasSize(10);
        }
    }

    @Test
    void aForgedForwardedForHeaderDoesNotEscapeTheLimit() throws Exception {
        // The trusted proxy adds the real address last. Anything before it came from the client.
        for (int i = 0; i < 10; i++) {
            assertThat(login("user" + i + "@example.com", "198.51.100." + i + ", 203.0.113.1").statusCode())
                    .isEqualTo(401);
        }

        assertError(login("user10@example.com", "198.51.100.200, 203.0.113.1"), 429, "TOO_MANY_REQUESTS");
    }

    @Test
    void anIpv6BlockSharesOneLimit() throws Exception {
        for (int i = 1; i <= 10; i++) {
            assertThat(login("user" + i + "@example.com", "2001:db8:1:2::" + i).statusCode()).isEqualTo(401);
        }

        assertError(login("a@example.com", "2001:db8:1:2:ffff::1"), 429, "TOO_MANY_REQUESTS");
        assertThat(login("b@example.com", "2001:db8:1:3::1").statusCode()).isEqualTo(401);
    }

    @Test
    void storedBucketsHoldNoEmail() throws Exception {
        login("ann@example.com", "203.0.113.1");

        assertThat(jdbc.sql("SELECT bucket FROM rate_limit_counters").query(String.class).list())
                .hasSize(3)
                .allSatisfy(bucket -> assertThat(bucket).doesNotContain("ann@"));
    }

    @Test
    void expiredRowsAreRemoved() {
        jdbc.sql("INSERT INTO rate_limit_counters (bucket, requests, window_ends_at) "
                + "VALUES ('old', 1, now() - interval '1 hour')").update();

        // Some of these are refused, which does not matter: every hundredth check cleans up.
        for (int i = 0; i < 100; i++) {
            allowed("203.0.113.1", "ann");
        }

        assertThat(jdbc.sql("SELECT count(*) FROM rate_limit_counters WHERE bucket = 'old'")
                .query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM rate_limit_counters").query(Integer.class).single()).isPositive();
    }

    /** The caller's transaction must not keep a lock that the count, on its own connection, then waits for. */
    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void checkingInsideATransactionDoesNotBlockItself() {
        TransactionTemplate caller = new TransactionTemplate(transactions);
        // Every bucket is expired before each check, including the one check in a hundred that cleans up.
        for (int i = 0; i < 100; i++) {
            jdbc.sql("UPDATE rate_limit_counters SET window_ends_at = now() - interval '1 second'").update();
            caller.executeWithoutResult(status -> check("203.0.113.1", "ann"));
        }
    }

    @Test
    void aFailedCleanupDoesNotFailTheRequest() {
        jdbc.sql("INSERT INTO rate_limit_counters (bucket, requests, window_ends_at) "
                + "VALUES ('old', 1, now() - interval '1 hour')").update();
        jdbc.sql("CREATE FUNCTION refuse_delete() RETURNS trigger LANGUAGE plpgsql "
                + "AS 'BEGIN RAISE EXCEPTION ''no''; END'").update();
        jdbc.sql("CREATE TRIGGER refuse_delete BEFORE DELETE ON rate_limit_counters "
                + "FOR EACH ROW EXECUTE FUNCTION refuse_delete()").update();
        try {
            // The limit refuses most of these. Anything other than that refusal would be thrown out of allowed().
            for (int i = 0; i < 100; i++) {
                allowed("203.0.113.1", "ann");
            }
        } finally {
            jdbc.sql("DROP TRIGGER refuse_delete ON rate_limit_counters").update();
            jdbc.sql("DROP FUNCTION refuse_delete()").update();
        }
    }

    private void check(String address, String user) {
        limiter.checkClaimed("auth", properties.rateLimits().auth(), properties.rateLimits().authPerEmail(), address,
                user);
    }

    private boolean allowed(String address, String user) {
        try {
            check(address, user);
            return true;
        } catch (ApiException ex) {
            return false;
        }
    }

    private ApiClient signedIn(String forwardedFor) throws Exception {
        ApiClient client = new ApiClient(port);
        assertThat(client.post("/api/auth/login", Map.of("email", "ann@example.com", "password", PASSWORD),
                Map.of("X-Forwarded-For", forwardedFor)).statusCode()).isEqualTo(200);
        return client;
    }

    private static HttpResponse<String> logout(ApiClient client, String forwardedFor) throws Exception {
        return client.post("/api/auth/logout", null, Map.of("X-Forwarded-For", forwardedFor));
    }

    private int sessionCount() {
        return jdbc.sql("SELECT count(*) FROM spring_session").query(Integer.class).single();
    }

    private int counted(String prefix) {
        return jdbc.sql("SELECT requests FROM rate_limit_counters WHERE bucket LIKE ?").param(prefix + "%")
                .query(Integer.class).single();
    }

    private HttpResponse<String> signInAs(String email, String forwardedFor) throws Exception {
        return post("/api/auth/login", Map.of("email", email, "password", PASSWORD), forwardedFor);
    }

    private void register(String email, String address) throws Exception {
        HttpResponse<String> response = post("/api/auth/register", registration(email), address);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    private static Map<String, String> registration(String email) {
        return Map.of("email", email, "username", email.substring(0, email.indexOf('@')), "password", PASSWORD);
    }

    private HttpResponse<String> login(String email, String forwardedFor) throws Exception {
        return post("/api/auth/login", Map.of("email", email, "password", "wrong password here"), forwardedFor);
    }

    private HttpResponse<String> post(String path, Object body, String forwardedFor) throws Exception {
        return new ApiClient(port).post(path, body, Map.of("X-Forwarded-For", forwardedFor));
    }
}
