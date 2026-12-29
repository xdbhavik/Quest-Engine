package com.questengine.identity;

import static com.questengine.ApiClient.CSRF_COOKIE;
import static com.questengine.ApiClient.SESSION;
import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** Register, login and logout over HTTP against real PostgreSQL. */
// Rate limits are raised out of the way here. RateLimitIT covers them.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"management.server.port=0",
        "quest-engine.rate-limits.auth.per-ip.requests=10000",
        "quest-engine.rate-limits.auth.per-user.requests=10000",
        "quest-engine.rate-limits.auth-per-email.requests=10000"})
@Import(PostgresContainer.class)
class AuthIT {

    private static final String PASSWORD = "correct horse battery";
    private static final String SLOW_TO_LOWERCASE = "a" + "'\u03a3".repeat(21_700);

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcClient jdbc;
    @MockitoSpyBean
    private PasswordEncoder passwords;

    @BeforeEach
    void clear() {
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("DELETE FROM spring_session").update();
    }

    @Test
    void registerCreatesAnAccountWithoutSigningIn() throws Exception {
        ApiClient client = new ApiClient(port);
        HttpResponse<String> response = client.post("/api/auth/register",
                registration(" Ann@Example.COM ", " Ann_1 "));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        assertThat(client.cookie(SESSION)).isNull();
        Map<String, Object> row = jdbc.sql("SELECT * FROM users").query().singleRow();
        assertThat(row).containsEntry("email", "ann@example.com")
                .containsEntry("username", "ann_1")
                .containsEntry("timezone", "UTC")
                .containsEntry("daily_budget_minutes", 60)
                .containsEntry("role", "USER");
        assertThat((String) row.get("password_hash")).startsWith("{bcrypt}$2a$10$").doesNotContain(PASSWORD);
        assertThat(response.body()).doesNotContain("bcrypt", PASSWORD);
    }

    /** PolicyIT covers registering while there is a policy. */
    @Test
    void withoutAnApprovedPolicyNoneIsShownOrAccepted() throws Exception {
        HttpResponse<String> response = new ApiClient(port).get("/api/auth/policy");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"policy\":null}");

        // Whoever sends this was shown a policy that is no longer in force.
        Map<String, Object> body = registration("ann@example.com", "ann");
        body.put("acceptedPolicyVersion", 1);
        assertError(new ApiClient(port).post("/api/auth/register", body), 409, "POLICY_CHANGED");
        assertThat(userCount()).isZero();
    }

    @Test
    void registerKeepsAChosenTimezone() throws Exception {
        Map<String, Object> body = registration("ann@example.com", "ann");
        body.put("timezone", "Asia/Kolkata");
        assertThat(new ApiClient(port).post("/api/auth/register", body).statusCode()).isEqualTo(201);
        assertThat(jdbc.sql("SELECT timezone FROM users").query(String.class).single()).isEqualTo("Asia/Kolkata");
    }

    @ParameterizedTest
    @CsvSource({
            "ANN@example.com, other, email",
            "other@example.com, ANN, username",
    })
    void aDuplicateInAnotherLetterCaseIsRefused(String email, String username, String field) throws Exception {
        register("ann@example.com", "ann");

        JsonNode error = assertError(new ApiClient(port).post("/api/auth/register", registration(email, username)),
                409, "CONFLICT");

        assertThat(error.at("/details/field").asText()).isEqualTo(field);
        assertThat(userCount()).isEqualTo(1);
    }

    @Test
    void simultaneousDuplicatesGiveOneAccount() throws Exception {
        for (int round = 0; round < 3; round++) {
            clear();
            List<Callable<Integer>> calls = IntStream.range(0, 2)
                    .<Callable<Integer>>mapToObj(i -> () -> new ApiClient(port)
                            .post("/api/auth/register", registration("ann@example.com", "ann"))
                            .statusCode())
                    .toList();
            try (var executor = Executors.newFixedThreadPool(2)) {
                assertThat(executor.invokeAll(calls)).map(future -> future.get()).containsExactlyInAnyOrder(201, 409);
            }
            assertThat(userCount()).isEqualTo(1);
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "NULL", value = {
            "email|NULL",
            "email|''",
            "email|not-an-email",
            "email|ännie@example.com",
            "email|an n@example.com",
            "username|NULL",
            "username|ab",
            "username|abcdefghijklmnopqrstuvwxyz01234",
            "username|has space",
            "username|ännie",
            "password|NULL",
            "password|elevenchars",
            "timezone|+05:30",
            "timezone|asia/kolkata",
            "timezone|Mars/Olympus",
            "timezone|''",
    })
    void eachInvalidFieldIsRefused(String field, String value) throws Exception {
        Map<String, Object> body = registration("ann@example.com", "ann");
        body.put(field, value);

        JsonNode error = assertError(new ApiClient(port).post("/api/auth/register", body), 400, "VALIDATION_FAILED");

        assertThat(error.at("/details/fields").findValuesAsText("field")).containsOnly(field);
        assertThat(userCount()).isZero();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "register|email|123456789012",
            "register|username|12345",
            "register|username|true",
            "register|password|123456789012",
            "register|password|true",
            "register|password|123456789012.5",
            "register|timezone|1",
            "login|email|true",
            "login|password|123456789012",
            "login|password|false",
            "login|password|1.5",
    })
    void aNumberOrBooleanWhereTextBelongsIsRefused(String endpoint, String field, String value) throws Exception {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("email", "\"ann@example.com\"");
        fields.put("password", "\"" + PASSWORD + "\"");
        if (endpoint.equals("register")) {
            fields.put("username", "\"ann\"");
        }
        fields.put(field, value);
        String body = fields.entrySet().stream()
                .map(entry -> "\"" + entry.getKey() + "\":" + entry.getValue())
                .collect(Collectors.joining(",", "{", "}"));

        assertError(new ApiClient(port).post("/api/auth/" + endpoint, body), 400, "MALFORMED_JSON");

        assertThat(userCount()).isZero();
    }

    /**
     * Lowercasing this takes quadratic time, many seconds, and nobody has to be signed in to send it. The app lowercases
     * emails and usernames, and Spring lowercases exception messages, which quote any rejected value.
     */
    @ParameterizedTest
    @CsvSource({
            "register, email",
            "register, username",
            "register, password",
            "login, email",
            "login, password",
    })
    void manyCapitalSigmasAreRefusedQuickly(String endpoint, String field) throws Exception {
        Map<String, Object> body = endpoint.equals("register")
                ? registration("ann@example.com", "ann")
                : new HashMap<>(Map.of("email", "ann@example.com", "password", PASSWORD));
        body.put(field, SLOW_TO_LOWERCASE);
        ApiClient client = new ApiClient(port);

        HttpResponse<String> response = assertTimeout(Duration.ofSeconds(5),
                () -> client.post("/api/auth/" + endpoint, body));

        assertError(response, 400, "VALIDATION_FAILED");
        assertThat(userCount()).isZero();
    }

    /** An unknown field's name is quoted in the exception message too. */
    @Test
    void manyCapitalSigmasInAFieldNameAreRefusedQuickly() throws Exception {
        Map<String, Object> body = registration("ann@example.com", "ann");
        body.put(SLOW_TO_LOWERCASE, "x");
        ApiClient client = new ApiClient(port);

        HttpResponse<String> response = assertTimeout(Duration.ofSeconds(5),
                () -> client.post("/api/auth/register", body));

        assertError(response, 400, "MALFORMED_JSON");
        assertThat(userCount()).isZero();
    }

    /** Hibernate's own email check fails with an exception on this domain, which was a 500. */
    @Test
    void aDomainTooOddToConvertIsRefused() throws Exception {
        Map<String, Object> body = registration("a@a" + "\u0301".repeat(2000), "ann");

        JsonNode error = assertError(new ApiClient(port).post("/api/auth/register", body), 400, "VALIDATION_FAILED");

        assertThat(error.at("/details/fields").findValuesAsText("field")).containsOnly("email");
        assertThat(userCount()).isZero();
    }

    @Test
    void unknownRegistrationFieldsAreRefused() throws Exception {
        Map<String, Object> body = registration("ann@example.com", "ann");
        body.put("role", "ADMIN");
        assertError(new ApiClient(port).post("/api/auth/register", body), 400, "MALFORMED_JSON");
        assertThat(userCount()).isZero();
    }

    @Test
    void passwordsAreLimitedTo72BytesNotCharacters() throws Exception {
        // 24 three-byte characters are exactly 72 bytes.
        String longest = "€".repeat(24);
        assertThat(longest.getBytes(StandardCharsets.UTF_8)).hasSize(72);
        for (String tooLong : List.of(longest + "a", "a".repeat(73))) {
            Map<String, Object> body = registration("ann@example.com", "ann");
            body.put("password", tooLong);
            assertError(new ApiClient(port).post("/api/auth/register", body), 400, "VALIDATION_FAILED");
        }
        Map<String, Object> body = registration("ann@example.com", "ann");
        body.put("password", longest);
        assertThat(new ApiClient(port).post("/api/auth/register", body).statusCode()).isEqualTo(201);
        assertThat(login(new ApiClient(port), "ann@example.com", longest).statusCode()).isEqualTo(200);
        // bcrypt alone would ignore the extra byte and let this in.
        assertError(login(new ApiClient(port), "ann@example.com", longest + "a"), 400, "VALIDATION_FAILED");
    }

    @Test
    void loginReturnsTheProfileAndSetsAProtectedCookie() throws Exception {
        register("ann@example.com", "ann");
        ApiClient client = new ApiClient(port);

        HttpResponse<String> response = login(client, " ANN@example.com ", PASSWORD);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode me = ApiClient.body(response);
        assertThat(me.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "username", "email", "role",
                "timezone", "dailyBudgetMinutes", "streak", "xp", "cacheSharing");
        assertThat(me.get("email").asText()).isEqualTo("ann@example.com");
        assertThat(me.get("role").asText()).isEqualTo("USER");
        assertThat(me.at("/streak/current").asInt()).isZero();
        assertThat(response.body()).doesNotContain("bcrypt", "password", PASSWORD);
        assertThat(ApiClient.setCookieHeader(response, SESSION))
                .contains("HttpOnly", "SameSite=Lax", "; Secure", "Path=/", "Max-Age=2592000");
    }

    @Test
    void theStoredSessionHoldsNoEmailOrPassword() throws Exception {
        register("ann@example.com", "ann");
        login(new ApiClient(port), "ann@example.com", PASSWORD);

        String userId = jdbc.sql("SELECT id::text FROM users").query(String.class).single();
        assertThat(jdbc.sql("SELECT principal_name FROM spring_session").query(String.class).single())
                .isEqualTo(userId);
        for (byte[] attribute : jdbc.sql("SELECT attribute_bytes FROM spring_session_attributes")
                .query(byte[].class).list()) {
            assertThat(new String(attribute, StandardCharsets.ISO_8859_1))
                    .doesNotContain("ann@example.com", PASSWORD, "bcrypt", "com.questengine");
        }
    }

    @Test
    void wrongPasswordAndUnknownEmailLookTheSame() throws Exception {
        register("ann@example.com", "ann");
        clearInvocations(passwords);

        HttpResponse<String> wrong = login(new ApiClient(port), "ann@example.com", "wrong password here");
        HttpResponse<String> unknown = login(new ApiClient(port), "nobody@example.com", PASSWORD);

        assertError(wrong, 401, "INVALID_CREDENTIALS");
        assertThat(unknown.statusCode()).isEqualTo(wrong.statusCode());
        assertThat(unknown.body()).isEqualTo(wrong.body());
        // Both ran the slow hash check, so timing does not tell them apart either.
        verify(passwords, times(2)).matches(any(), anyString());
        assertThat(jdbc.sql("SELECT count(*) FROM spring_session").query(Integer.class).single()).isZero();
    }

    @Test
    void loginIssuesANewSessionAndEndsTheOldOne() throws Exception {
        register("ann@example.com", "ann");
        ApiClient client = new ApiClient(port);
        login(client, "ann@example.com", PASSWORD);
        String first = client.cookie(SESSION);
        String firstToken = client.cookie(CSRF_COOKIE);

        login(client, "ann@example.com", PASSWORD);

        assertThat(client.cookie(SESSION)).isNotEqualTo(first);
        assertThat(client.cookie(CSRF_COOKIE)).isNotBlank().isNotEqualTo(firstToken);
        assertError(new ApiClient(port).setCookie(SESSION, first).get("/api/me"), 401, "UNAUTHORIZED");
        assertThat(jdbc.sql("SELECT count(*) FROM spring_session").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void anIdPlantedBeforeLoginIsNotAdopted() throws Exception {
        register("ann@example.com", "ann");
        String planted = Base64.getEncoder().encodeToString("planted-session".getBytes(StandardCharsets.UTF_8));
        ApiClient client = new ApiClient(port).setCookie(SESSION, planted);

        login(client, "ann@example.com", PASSWORD);

        assertThat(client.cookie(SESSION)).isNotEqualTo(planted);
        assertError(new ApiClient(port).setCookie(SESSION, planted).get("/api/me"), 401, "UNAUTHORIZED");
    }

    @Test
    void logoutRevokesTheCookie() throws Exception {
        register("ann@example.com", "ann");
        ApiClient client = new ApiClient(port);
        login(client, "ann@example.com", PASSWORD);
        String session = client.cookie(SESSION);
        String token = client.cookie(CSRF_COOKIE);

        HttpResponse<String> response = client.post("/api/auth/logout", null);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(204);
        assertThat(client.cookie(SESSION)).isNull();
        assertThat(client.cookie(CSRF_COOKIE)).isNotBlank().isNotEqualTo(token);
        assertThat(jdbc.sql("SELECT count(*) FROM spring_session").query(Integer.class).single()).isZero();
        assertError(new ApiClient(port).setCookie(SESSION, session).post("/api/auth/logout", null),
                401, "UNAUTHORIZED");
    }

    @Test
    void anExpiredSessionIsRefused() throws Exception {
        register("ann@example.com", "ann");
        ApiClient client = new ApiClient(port);
        login(client, "ann@example.com", PASSWORD);
        long eightDays = 8L * 24 * 60 * 60 * 1000;
        jdbc.sql("UPDATE spring_session SET last_access_time = last_access_time - ?, expiry_time = expiry_time - ?")
                .params(eightDays, eightDays)
                .update();

        assertError(client.post("/api/auth/logout", null), 401, "UNAUTHORIZED");
        assertThat(jdbc.sql("SELECT count(*) FROM spring_session").query(Integer.class).single()).isZero();
    }

    private void register(String email, String username) throws Exception {
        HttpResponse<String> response = new ApiClient(port).post("/api/auth/register", registration(email, username));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    private static HttpResponse<String> login(ApiClient client, String email, String password) throws Exception {
        return client.post("/api/auth/login", Map.of("email", email, "password", password));
    }

    private static Map<String, Object> registration(String email, String username) {
        return new HashMap<>(Map.of("email", email, "username", username, "password", PASSWORD));
    }

    private int userCount() {
        return jdbc.sql("SELECT count(*) FROM users").query(Integer.class).single();
    }
}
