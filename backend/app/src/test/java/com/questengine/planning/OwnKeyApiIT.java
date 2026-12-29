package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static com.questengine.ApiClient.body;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;

/** Adding, replacing and removing one's own provider key over HTTP (task 2.4b.2), with a stub for the providers. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"management.server.port=0",
        "quest-engine.jobs.sweep=1h", "quest-engine.own-keys.providers=groq,openrouter", OwnKeySecrets.ONE_IS_SET,
        "GROQ_API_KEY=", "ANTHROPIC_API_KEY=made-up-key-of-ours",
        "quest-engine.rate-limits.ai-key.per-user.requests=4",
        "quest-engine.ai.models[groq/one].plans-per-month=1000",
        "quest-engine.ai.models[groq/one].job-input-tokens=45000",
        "quest-engine.ai.models[groq/one].job-output-tokens=24000",
        "quest-engine.ai.models[groq/one].input-price=1",
        "quest-engine.ai.models[groq/one].output-price=10",
        "quest-engine.ai.models[groq/placeholder-model].plans-per-month=1000",
        "quest-engine.ai.models[groq/placeholder-model].job-input-tokens=45000",
        "quest-engine.ai.models[groq/placeholder-model].job-output-tokens=24000",
        "quest-engine.ai.models[groq/placeholder-model].input-price=1",
        "quest-engine.ai.models[groq/placeholder-model].output-price=10",
        "quest-engine.ai.models[anthropic/two].plans-per-month=1000",
        "quest-engine.ai.models[anthropic/two].job-input-tokens=45000",
        "quest-engine.ai.models[anthropic/two].job-output-tokens=24000",
        "quest-engine.ai.models[anthropic/two].input-price=1",
        "quest-engine.ai.models[anthropic/two].output-price=10",
        "quest-engine.ai.model=anthropic/two"})
@Import({PostgresContainer.class, OwnKeyApiIT.Beans.class})
@DirtiesContext
class OwnKeyApiIT {

    private static final String PATH = "/api/me/ai-keys";
    private static final String KEY = "made-up-key-1";

    @LocalServerPort
    private int port;
    @Autowired
    private StubProvider stub;
    @Autowired
    private OwnKeyStore store;
    @Autowired
    private JdbcClient jdbc;

    @TestConfiguration(proxyBeanMethods = false)
    static class Beans {

        @Bean
        StubProvider stub() {
            return new StubProvider();
        }

        @Bean
        @Primary
        ProviderKeyCheck stubbedCheck(StubProvider stub) {
            return new ProviderKeyCheck(any -> stub.address(), Duration.ofSeconds(10));
        }
    }

    @BeforeEach
    @AfterEach
    void clear() {
        stub.received().clear();
        stub.replies(200, "{}");
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jdbc.sql("DELETE FROM spring_session").update();
        Jobs.clear(jdbc);
    }

    @Test
    void aKeyIsCheckedSavedListedReplacedAndRemovedAndNeverShown() throws Exception {
        ApiClient ann = signIn("ann");
        assertThat(ann.get(PATH).body()).isEqualTo("[]");
        Instant before = Instant.now().minusSeconds(60);

        HttpResponse<String> saved = put(ann, "groq", KEY);

        assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
        assertThat(stub.only().headers().getFirst("Authorization")).isEqualTo("Bearer " + KEY);
        JsonNode entry = body(saved);
        assertThat(entry.fieldNames()).toIterable().containsExactlyInAnyOrder("provider", "checkedAt", "status");
        assertThat(entry.get("provider").asText()).isEqualTo("groq");
        assertThat(entry.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(Instant.parse(entry.get("checkedAt").asText())).isAfter(before);
        assertThat(body(ann.get(PATH)).get(0)).isEqualTo(entry);

        assertThat(put(ann, "groq", " made-up-key-2\n").statusCode()).isEqualTo(200);
        assertThat(body(ann.get(PATH))).hasSize(1);
        assertThat(keyOf("ann")).isEqualTo("made-up-key-2");

        assertThat(ann.delete(PATH + "/groq").statusCode()).isEqualTo(204);
        assertThat(ann.delete(PATH + "/groq").statusCode()).as("again").isEqualTo(204);
        assertThat(ann.get(PATH).body()).isEqualTo("[]");
        assertThat(rows()).isZero();
    }

    @Test
    void aRefusedKeyOrOneThatCannotBeCheckedIsNotSavedAndTheOldOneStays() throws Exception {
        ApiClient ann = signIn("ann");
        assertThat(put(ann, "groq", KEY).statusCode()).isEqualTo(200);
        String refusal = "{\"error\":\"wrong key: wrong-key\"}";

        stub.replies(401, refusal);
        assertThat(assertError(put(ann, "groq", "wrong-key"), 400, "AI_KEY_REFUSED").toString())
                .doesNotContain("wrong-key");
        stub.replies(500, refusal);
        assertThat(assertError(put(ann, "groq", "wrong-key"), 503, "AI_KEY_NOT_CHECKED").toString())
                .doesNotContain("wrong-key");

        assertThat(keyOf("ann")).isEqualTo(KEY);
        assertThat(rows()).isOne();
    }

    @Test
    void checksAreLimitedForAUserAndARefusedRequestReachesNoProvider() throws Exception {
        ApiClient ann = signIn("ann");
        stub.replies(401, "{}");
        assertError(put(ann, "groq", KEY), 400, "AI_KEY_REFUSED");
        // What is no key counts too, though the provider is not asked.
        assertError(put(ann, "groq", "two words"), 400, "VALIDATION_FAILED");
        assertError(put(ann, "groq", KEY), 400, "AI_KEY_REFUSED");
        assertError(put(ann, "groq", KEY), 400, "AI_KEY_REFUSED");

        assertError(put(ann, "groq", KEY), 429, "TOO_MANY_REQUESTS");

        assertThat(stub.received()).hasSize(3);
        assertThat(ann.delete(PATH + "/groq").statusCode()).as("removing is not limited").isEqualTo(204);
        assertError(put(signIn("bob"), "groq", KEY), 400, "AI_KEY_REFUSED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "sk", "\"marker\"", "[\"marker\"]", "{}", "{\"key\":marker}", "{\"key\":null}",
            "{\"key\":12345}", "{\"key\":{\"a\":\"marker\"}}", "{\"key\":\"a\",\"marker\":1}", "{\"KEY\":\"marker\"}"})
    void aBodyThatIsNotOneKeyIsRefusedWithoutBeingRepeated(String body) throws Exception {
        JsonNode error = assertError(signIn("ann").put(PATH + "/groq", body), 400, "MALFORMED_JSON");

        assertThat(error.toString()).doesNotContain("marker");
        assertThat(stub.received()).isEmpty();
    }

    @Test
    void whatCannotBeAKeyIsRefusedWithoutBeingRepeated() throws Exception {
        ApiClient ann = signIn("ann");
        for (String unusable : List.of("", "marker marker", "marker\nX-Other: 1", "m".repeat(501))) {
            assertThat(assertError(put(ann, "groq", unusable), 400, "VALIDATION_FAILED").toString())
                    .contains("\"key\"").doesNotContain("marker", "mmm");
        }
        assertThat(stub.received()).isEmpty();
    }

    @Test
    void aProviderThatIsNotSwitchedOnTakesNoKeyButStillGivesUpAnOldOne() throws Exception {
        ApiClient ann = signIn("ann");
        assertError(put(ann, "openai", KEY), 503, "OWN_KEYS_UNAVAILABLE");
        assertError(put(ann, "nobody", KEY), 404, "NOT_FOUND");
        assertError(put(ann, "GROQ", KEY), 404, "NOT_FOUND");
        assertError(ann.delete(PATH + "/nobody"), 404, "NOT_FOUND");
        assertThat(stub.received()).isEmpty();

        // Saved while it was still switched on.
        UUID id = idOf("ann");
        store.save(id, AiProvider.OPENAI, OwnKeySecrets.cipher(1, OwnKeySecrets.ONE)
                .seal(id, AiProvider.OPENAI, ProviderKey.of(KEY)), 0).orElseThrow();
        assertThat(body(ann.get(PATH)).get(0).get("provider").asText()).isEqualTo("openai");
        assertThat(ann.delete(PATH + "/openai").statusCode()).isEqualTo(204);
        assertThat(rows()).isZero();
    }

    @Test
    void nobodySeesOrRemovesTheKeyOfAnother() throws Exception {
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");
        assertThat(put(ann, "groq", "key-of-ann").statusCode()).isEqualTo(200);

        assertThat(bob.get(PATH).body()).isEqualTo("[]");
        assertThat(bob.delete(PATH + "/groq").statusCode()).isEqualTo(204);
        assertThat(put(bob, "groq", "key-of-bob").statusCode()).isEqualTo(200);

        assertThat(keyOf("ann")).isEqualTo("key-of-ann");
        assertThat(keyOf("bob")).isEqualTo("key-of-bob");
    }

    @Test
    void aKeyRemovedWhileAnotherIsCheckedStaysRemoved() throws Exception {
        ApiClient ann = signIn("ann");
        assertThat(put(ann, "groq", KEY).statusCode()).isEqualTo(200);

        HttpResponse<String> late = whileChecking(ann, "slow-key",
                () -> assertThat(ann.delete(PATH + "/groq").statusCode()).isEqualTo(204));

        assertError(late, 409, "AI_KEY_CHANGED");
        assertThat(rows()).isZero();
        // The same without a key to begin with.
        assertError(whileChecking(ann, "slow-key",
                () -> assertThat(ann.delete(PATH + "/groq").statusCode()).isEqualTo(204)), 409, "AI_KEY_CHANGED");
        assertThat(rows()).isZero();
        assertThat(put(ann, "groq", "after-all").statusCode()).as("trying again").isEqualTo(200);
        assertThat(keyOf("ann")).isEqualTo("after-all");
    }

    @Test
    void aKeySavedWhileAnotherIsCheckedStands() throws Exception {
        ApiClient ann = signIn("ann");

        HttpResponse<String> late = whileChecking(ann, "slow-key",
                () -> assertThat(put(ann, "groq", "quick-key").statusCode()).isEqualTo(200));

        assertError(late, 409, "AI_KEY_CHANGED");
        assertThat(keyOf("ann")).isEqualTo("quick-key");
        assertThat(rows()).isOne();
    }

    @Test
    void whatOthersDoOrOneDoesWithAnotherProviderHoldsNoKeyUp() throws Exception {
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");

        HttpResponse<String> late = whileChecking(ann, "slow-key", () -> {
            assertThat(put(bob, "groq", "key-of-bob").statusCode()).isEqualTo(200);
            assertThat(bob.delete(PATH + "/groq").statusCode()).isEqualTo(204);
            assertThat(put(ann, "openrouter", "other-key").statusCode()).isEqualTo(200);
            assertThat(ann.delete(PATH + "/openrouter").statusCode()).isEqualTo(204);
        });

        assertThat(late.statusCode()).as(late.body()).isEqualTo(200);
        assertThat(keyOf("ann")).isEqualTo("slow-key");
    }

    private interface Step {
        void run() throws Exception;
    }

    /** Saves this key with a provider that answers for it only once the step is done. */
    private HttpResponse<String> whileChecking(ApiClient client, String key, Step step) throws Exception {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);
        stub.replies(exchange -> {
            if (StubProvider.current().key().equals(key)) {
                asked.countDown();
                try {
                    done.await(8, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            StubProvider.json(200, "{}").send(exchange);
        });
        Map<String, String> csrf = client.csrfHeaders();
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> late = thread.submit(
                    () -> client.send("PUT", PATH + "/groq", Map.of("key", key), csrf));
            try {
                assertThat(asked.await(10, TimeUnit.SECONDS)).isTrue();
                step.run();
            } finally {
                done.countDown();
            }
            return late.get(30, TimeUnit.SECONDS);
        }
    }

    /** Whoever comes too late is told so, and what was confirmed to somebody is what is there. */
    @Test
    void theSameUserSavingTwiceAtOnceHasOneKey() throws Exception {
        ApiClient ann = signIn("ann");
        Map<String, String> csrf = ann.csrfHeaders();
        CyclicBarrier start = new CyclicBarrier(4);
        List<Future<Integer>> calls = new ArrayList<>();
        List<String> saved = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 4; i++) {
                String key = "key-" + i;
                calls.add(threads.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return ann.send("PUT", PATH + "/groq", Map.of("key", key), csrf).statusCode();
                }));
            }
            for (int i = 0; i < 4; i++) {
                int status = calls.get(i).get(30, TimeUnit.SECONDS);
                assertThat(status).isIn(200, 409);
                if (status == 200) {
                    saved.add("key-" + i);
                }
            }
        }
        assertThat(rows()).isOne();
        assertThat(saved).contains(keyOf("ann"));
        assertThat(jdbc.sql("SELECT changes FROM user_key_changes").query(Integer.class).single())
                .isEqualTo(saved.size());
    }

    @Test
    void signingInAndTheCsrfTokenAreNeeded() throws Exception {
        ApiClient stranger = new ApiClient(port);
        assertError(stranger.get(PATH), 401, "UNAUTHORIZED");
        assertError(stranger.get("/api/ai-models"), 401, "UNAUTHORIZED");
        assertError(put(stranger, "groq", KEY), 401, "UNAUTHORIZED");
        assertError(stranger.delete(PATH + "/groq"), 401, "UNAUTHORIZED");
        assertError(signIn("ann").send("PUT", PATH + "/groq", Map.of("key", KEY), Map.of()), 403, "FORBIDDEN");
        assertThat(stub.received()).isEmpty();
    }

    /** Ours is the one in use. Their own are those of providers that are switched on, a placeholder never. */
    @Test
    void theModelsAreListedForEachKindOfKey() throws Exception {
        assertThat(body(signIn("ann").get("/api/ai-models")))
                .isEqualTo(Jobs.input("{\"ours\": [\"anthropic/two\"], \"own\": [\"groq/one\"]}"));
    }

    private static HttpResponse<String> put(ApiClient client, String provider, String key) throws Exception {
        return client.put(PATH + "/" + provider, Map.of("key", key));
    }

    /** The one key that the user has. */
    private String keyOf(String username) {
        KeyCipher cipher = OwnKeySecrets.cipher(1, OwnKeySecrets.ONE);
        OwnKeyStore.Stored key = store.encryptedBefore(Integer.MAX_VALUE, new UUID(0, 0), 100).stream()
                .filter(stored -> stored.owner().equals(idOf(username))).findFirst().orElseThrow();
        return cipher.open(key.owner(), key.provider(), key.sealed()).getValue();
    }

    private int rows() {
        return jdbc.sql("SELECT count(*) FROM user_api_keys").query(Integer.class).single();
    }

    private UUID idOf(String username) {
        return jdbc.sql("SELECT id FROM users WHERE username = ?").param(username).query(UUID.class).single();
    }

    private ApiClient signIn(String username) throws Exception {
        return SignIn.with(port, username);
    }
}
