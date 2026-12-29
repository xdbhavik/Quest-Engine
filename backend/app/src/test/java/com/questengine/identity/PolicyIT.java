package com.questengine.identity;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Accepting the policy, with a made-up version 2 in force (task 2.2.8). AuthIT covers having no policy. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@Import(PostgresContainer.class)
@DirtiesContext
class PolicyIT {

    private static final String PASSWORD = "correct horse battery";
    private static final String TEXT = "Made-up text, version 2.\nWith <b>markup</b> shown as written.";

    @TempDir
    private static Path folder;

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcClient jdbc;

    @DynamicPropertySource
    static void policy(DynamicPropertyRegistry registry) {
        PolicyFixtures files = new PolicyFixtures(folder).approved(1, "Made-up text, version 1.").approved(2, TEXT)
                .draft(3, "A draft.");
        registry.add("quest-engine.policy.location", files::location);
    }

    @BeforeEach
    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("DELETE FROM spring_session").update();
    }

    @Test
    void anyoneCanReadThePolicyInForceButNotWriteToIt() throws Exception {
        ApiClient nobody = new ApiClient(port);

        HttpResponse<String> response = nobody.get("/api/auth/policy");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode policy = ApiClient.body(response).get("policy");
        assertThat(policy.fieldNames()).toIterable().containsExactlyInAnyOrder("version", "text");
        assertThat(policy.get("version").asInt()).isEqualTo(2);
        assertThat(policy.get("text").asText()).isEqualTo(TEXT);
        assertError(nobody.post("/api/auth/policy", Map.of("version", 3)), 401, "UNAUTHORIZED");
    }

    @Test
    void registeringStoresTheAcceptanceWithTheAccountAndSharesNothing() throws Exception {
        assertThat(register("ann", 2).statusCode()).isEqualTo(201);

        Map<String, Object> row = jdbc.sql("SELECT a.version, a.accepted_at, u.username, u.cache_sharing_since "
                + "FROM policy_acceptances a JOIN users u ON u.id = a.user_id").query().singleRow();
        assertThat(row).containsEntry("version", 2).containsEntry("username", "ann")
                .containsEntry("cache_sharing_since", null);
        assertThat(row.get("accepted_at")).isNotNull();
    }

    @Test
    void registeringWithoutAcceptingIsRefusedAndNamesTheField() throws Exception {
        JsonNode error = assertError(register("ann", null), 400, "VALIDATION_FAILED");

        assertThat(error.at("/details/fields").findValuesAsText("field")).containsExactly("acceptedPolicyVersion");
        assertThat(count("users")).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 3, 0, -2, Integer.MAX_VALUE})
    void registeringWithAnotherVersionIsRefused(int version) throws Exception {
        assertError(register("ann", version), 409, "POLICY_CHANGED");

        assertThat(count("users")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "\"2\"", "2.0", "[2]"})
    void theVersionMustBeAWholeNumber(String version) throws Exception {
        String body = "{\"email\":\"a@example.com\",\"username\":\"ann\",\"password\":\"" + PASSWORD
                + "\",\"acceptedPolicyVersion\":" + version + "}";

        assertError(new ApiClient(port).post("/api/auth/register", body), 400, "MALFORMED_JSON");

        assertThat(count("users")).isZero();
    }

    @Test
    void aTakenEmailLeavesNoAcceptanceBehind() throws Exception {
        register("ann", 2);

        Map<String, Object> again = registration("bob", 2);
        again.put("email", "ann@example.com");
        assertError(new ApiClient(port).post("/api/auth/register", again), 409, "CONFLICT");

        assertThat(count("policy_acceptances")).isEqualTo(1);
    }

    @Test
    void anAccountIsNotKeptIfItsAcceptanceCannotBeStored() throws Exception {
        jdbc.sql("ALTER TABLE policy_acceptances ADD CONSTRAINT test_refuses CHECK (version <> 2)").update();
        try {
            assertError(register("ann", 2), 500, "INTERNAL_ERROR");
            assertThat(count("users")).isZero();
        } finally {
            jdbc.sql("ALTER TABLE policy_acceptances DROP CONSTRAINT test_refuses").update();
        }
    }

    @Test
    void meSaysThatTheCurrentVersionIsAccepted() throws Exception {
        register("ann", 2);
        ApiClient ann = new ApiClient(port);

        for (HttpResponse<String> response : List.of(signIn(ann, "ann"), ann.get("/api/me"),
                ann.patch("/api/me", Map.of("dailyBudgetMinutes", 30)))) {
            assertPolicy(response, true);
        }
    }

    /** An account that accepted version 1, before version 2 came into force. */
    @Test
    void anOldAcceptanceDoesNotCountUntilRenewedAndTheAppIsNotBlocked() throws Exception {
        ApiClient ann = signedInWithout("ann");
        jdbc.sql("INSERT INTO policy_acceptances (user_id, version) SELECT id, 1 FROM users").update();

        assertPolicy(ann.get("/api/me"), false);
        assertThat(ann.get("/api/roadmaps").statusCode()).isEqualTo(200);
        assertThat(ann.post("/api/roadmaps", "{}").statusCode()).as("reached the endpoint").isEqualTo(400);

        assertPolicy(accept(ann, 2), true);
        assertPolicy(ann.get("/api/me"), true);
        assertThat(jdbc.sql("SELECT version FROM policy_acceptances ORDER BY version").query(Integer.class).list())
                .containsExactly(1, 2);
    }

    @Test
    void anAccountMadeBeforeThereWasAPolicyCanAcceptIt() throws Exception {
        ApiClient ann = signedInWithout("ann");
        assertPolicy(ann.get("/api/me"), false);

        assertPolicy(accept(ann, 2), true);
    }

    @Test
    void oneUsersAcceptanceIsNotAnothers() throws Exception {
        ApiClient ann = signedInWithout("ann");
        ApiClient bob = signedInWithout("bob");

        accept(ann, 2);

        assertPolicy(bob.get("/api/me"), false);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"version\":1}", "{\"version\":3}"})
    void onlyTheVersionInForceCanBeAccepted(String body) throws Exception {
        ApiClient ann = signedInWithout("ann");

        assertError(ann.post("/api/me/policy-acceptances", body), 409, "POLICY_CHANGED");

        assertThat(count("policy_acceptances")).isZero();
    }

    @Test
    void acceptingNeedsAVersionAndASession() throws Exception {
        assertError(signedInWithout("ann").post("/api/me/policy-acceptances", "{}"), 400, "VALIDATION_FAILED");
        assertError(accept(new ApiClient(port), 2), 401, "UNAUTHORIZED");
    }

    @Test
    void acceptingAgainAlsoAtTheSameMomentKeepsTheFirstTime() throws Exception {
        ApiClient ann = signedInWithout("ann");
        Map<String, String> headers = ann.csrfHeaders();
        List<Callable<Integer>> calls = IntStream.range(0, 5)
                .<Callable<Integer>>mapToObj(i -> () -> ann.send("POST", "/api/me/policy-acceptances",
                        Map.of("version", 2), headers).statusCode())
                .toList();
        try (var executor = Executors.newFixedThreadPool(5)) {
            assertThat(executor.invokeAll(calls)).map(future -> future.get()).containsOnly(200);
        }
        Object first = jdbc.sql("SELECT accepted_at FROM policy_acceptances").query().singleValue();

        accept(ann, 2);

        assertThat(jdbc.sql("SELECT accepted_at FROM policy_acceptances").query().singleValue()).isEqualTo(first);
    }

    @Test
    void anAccountThatIsGoneCannotAccept() throws Exception {
        ApiClient ann = signedInWithout("ann");
        jdbc.sql("DELETE FROM users").update();

        assertError(accept(ann, 2), 401, "UNAUTHORIZED");
    }

    @Test
    void theTableRefusesARepeatAnImpossibleVersionAndAnUnknownUser() throws Exception {
        signedInWithout("ann");
        UUID ann = jdbc.sql("SELECT id FROM users").query(UUID.class).single();
        jdbc.sql("INSERT INTO policy_acceptances (user_id, version) VALUES (?, 1)").param(ann).update();

        refused("policy_acceptances_version_key", ann, 1);
        refused("policy_acceptances_version_positive", ann, 0);
        refused("policy_acceptances_user_fk", UUID.randomUUID(), 1);
    }

    private void refused(String constraint, UUID user, int version) {
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO policy_acceptances (user_id, version) VALUES (?, ?)")
                .params(user, version).update())
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining(constraint);
    }

    private static void assertPolicy(HttpResponse<String> response, boolean accepted) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode policy = ApiClient.body(response).get("policy");
        assertThat(policy.get("version").asInt()).isEqualTo(2);
        assertThat(policy.get("accepted").asBoolean()).isEqualTo(accepted);
    }

    /** Signed in to an account that has accepted nothing. */
    private ApiClient signedInWithout(String username) throws Exception {
        assertThat(register(username, 2).statusCode()).isEqualTo(201);
        jdbc.sql("DELETE FROM policy_acceptances").update();
        ApiClient client = new ApiClient(port);
        assertThat(signIn(client, username).statusCode()).isEqualTo(200);
        return client;
    }

    private static HttpResponse<String> accept(ApiClient client, int version) throws Exception {
        return client.post("/api/me/policy-acceptances", Map.of("version", version));
    }

    private static HttpResponse<String> signIn(ApiClient client, String username) throws Exception {
        return client.post("/api/auth/login", Map.of("email", username + "@example.com", "password", PASSWORD));
    }

    private HttpResponse<String> register(String username, Integer version) throws Exception {
        return new ApiClient(port).post("/api/auth/register", registration(username, version));
    }

    private static Map<String, Object> registration(String username, Integer version) {
        Map<String, Object> body = new HashMap<>(
                Map.of("email", username + "@example.com", "username", username, "password", PASSWORD));
        if (version != null) {
            body.put("acceptedPolicyVersion", version);
        }
        return body;
    }

    private int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }
}
