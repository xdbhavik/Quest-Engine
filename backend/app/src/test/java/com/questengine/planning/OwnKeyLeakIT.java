package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import com.questengine.TestData;
import com.questengine.blueprint.StartingLevel;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A user's key and our encryption secret are nowhere to be found after everything that is done with them, even with
 * logging at its most talkative (task 2.4b.5). Also, a plan that is found in the shared cache uses no key.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"management.server.port=0",
        "quest-engine.jobs.poll=50ms", "quest-engine.jobs.sweep=1h", "quest-engine.plan-cache.enabled=true",
        "quest-engine.own-keys.providers=anthropic,groq", OwnKeySecrets.ONE_IS_SET,
        OwnKeySecrets.TWO_IS_SET, "quest-engine.own-keys.secret-version=2",
        "ANTHROPIC_API_KEY=marker-of-ours-5c1f",
        "quest-engine.ai.model=anthropic/test-model",
        "quest-engine.ai.models[anthropic/test-model].plans-per-month=5",
        "quest-engine.ai.models[anthropic/test-model].job-input-tokens=45000",
        "quest-engine.ai.models[anthropic/test-model].job-output-tokens=24000",
        "quest-engine.ai.models[anthropic/test-model].input-price=1",
        "quest-engine.ai.models[anthropic/test-model].output-price=10"})
@Import({PostgresContainer.class, OwnKeyJobs.Beans.class})
@DirtiesContext
@AutoConfigureObservability(tracing = false)
@ExtendWith(OutputCaptureExtension.class)
class OwnKeyLeakIT {

    private static final String MARKER = "markerd41a";
    private static final String KEY = "made-up-" + MARKER + "-key";
    private static final String MODEL = "anthropic/test-model";
    /** In what the user asks for, so in the prompt too. */
    private static final String TOPIC = "markertopic7e2b";

    @LocalServerPort
    private int port;
    @LocalManagementPort
    private int managementPort;
    @Autowired
    private StubProvider stub;
    @Autowired
    private JobService jobs;
    @Autowired
    private JobStore store;
    @Autowired
    private OwnKeyStore keys;
    @Autowired
    private OwnKeyRotation rotation;
    @Autowired
    private PlanCache cache;
    @Autowired
    private ReadyPlans ready;
    @Autowired
    private TransactionTemplate transaction;
    @Autowired
    private LoggingSystem logging;
    @Autowired
    private JdbcClient jdbc;
    private final List<String> answers = new ArrayList<>();

    @BeforeEach
    @AfterEach
    void clear() {
        Jobs.clearJobs(jdbc);
        TestData.truncateRoadmaps(jdbc);
        for (String table : List.of("cache_events", "plan_cache", "rate_limit_counters", "spring_session")) {
            jdbc.sql("DELETE FROM " + table).update();
        }
        jdbc.sql("DELETE FROM users WHERE role = 'USER'").update();
        stub.received().clear();
    }

    @Test
    void theKeyIsInNoLogAnswerMetricOrTable(CapturedOutput output) throws Exception {
        logging.setLogLevel(LoggingSystem.ROOT_LOGGER_NAME, LogLevel.TRACE);
        logging.setLogLevel("org.springframework", LogLevel.TRACE);
        logging.setLogLevel("com.questengine", LogLevel.TRACE);
        try {
            useTheKeyInEveryWay();
        } finally {
            logging.setLogLevel("com.questengine", null);
            logging.setLogLevel("org.springframework", null);
            logging.setLogLevel(LoggingSystem.ROOT_LOGGER_NAME, LogLevel.INFO);
        }

        // The key was really there, and the logs were really talkative.
        assertThat(stub.received()).extracting(StubProvider.Received::key).contains(KEY);
        assertThat(output.getAll()).contains("\"DEBUG\"", "\"TRACE\"", "/api/me/ai-keys/anthropic");
        assertHidden("a log", output.getAll());
        assertThat(stub.received()).as("prompts").anySatisfy(
                sent -> assertThat(String.valueOf(sent.body())).containsIgnoringCase(TOPIC));
        assertThat(output.getAll().toLowerCase(Locale.ROOT).contains(TOPIC)).as("a log holds a prompt")
                .isFalse();
        assertThat(answers).hasSizeGreaterThan(15).allSatisfy(answer -> assertHidden("an answer", answer));
        String metrics = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + managementPort + "/actuator/prometheus")).build(),
                HttpResponse.BodyHandlers.ofString()).body();
        assertThat(metrics).contains("http_server_requests_seconds");
        assertHidden("a metric", metrics);
        assertThat(metrics.toLowerCase(Locale.ROOT).contains(TOPIC)).as("a metric holds a prompt").isFalse();
        List<String> tables = jdbc.sql("SELECT quote_ident(tablename) FROM pg_tables WHERE schemaname = 'public'")
                .query(String.class).list();
        assertThat(tables).contains("user_api_keys", "generation_jobs", "ai_usage", "rate_limit_counters");
        for (String table : tables) {
            assertHidden(table, jdbc.sql("SELECT coalesce(string_agg(t::text, ' '), '') FROM " + table + " t")
                    .query(String.class).single());
        }
        assertThat(jdbc.sql("SELECT count(*) FROM user_api_keys").query(Integer.class).single()).isOne();
    }

    private void useTheKeyInEveryWay() throws Exception {
        ApiClient ann = SignIn.with(port, "ann");
        UUID id = jdbc.sql("SELECT id FROM users WHERE username = 'ann'").query(UUID.class).single();
        String path = "/api/me/ai-keys/anthropic";
        String repeated = "{\"error\":{\"message\":\"no such key " + KEY + "\"}}";
        // Everything that can be wrong with a request to save it.
        for (String body : List.of("\"" + KEY + "\"", MARKER, "{\"key\":" + MARKER + "}", "[\"" + KEY + "\"]",
                "{\"key\":\"" + KEY + "\",\"other\":1}", "{\"key\":\"" + KEY + " x\"}", "{\"key\":[\"" + KEY + "\"]}")) {
            answers.add(ann.put(path, body).body());
        }
        answers.add(ann.put("/api/me/ai-keys/openai", Map.of("key", KEY)).body());
        answers.add(ann.send("PUT", path, Map.of("key", KEY), Map.of()).body());
        for (int status : new int[] {401, 500}) {
            stub.replies(status, repeated);
            answers.add(ann.put(path, Map.of("key", KEY)).body());
        }
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        stub.replies(200, repeated);
        answers.add(ann.put(path, Map.of("key", KEY)).body());
        answers.add(ann.get("/api/me/ai-keys").body());
        answers.add(ann.get("/api/ai-models").body());
        answers.add(ann.get("/api/me").body());

        // Every way a call can end.
        generate(ann, id, 200, ProviderAnswers.answer(AiProvider.ANTHROPIC, Drafts.valid().toString(), "end_turn"),
                "SUCCEEDED");
        generate(ann, id, 400, repeated, "FAILED");
        generate(ann, id, 200, repeated, "FAILED");
        generate(ann, id, 401, repeated, "FAILED");

        // A row that is encrypted again, and one that cannot be read.
        store(id, OwnKeySecrets.cipher(1, OwnKeySecrets.ONE));
        rotation.rotate();
        assertThat(jdbc.sql("SELECT secret_version FROM user_api_keys").query(Integer.class).single()).isEqualTo(2);
        jdbc.sql("UPDATE user_api_keys SET secret_version = 1").update();
        rotation.rotate();
        generate(ann, id, 200, "{}", "FAILED");
        answers.add(ann.delete(path).body());
        stub.replies(200, "{}");
        answers.add(ann.put(path, Map.of("key", KEY)).body());
    }

    /** The user's key again, as another instance with this secret would save it. */
    private void store(UUID id, KeyCipher cipher) {
        keys.save(id, AiProvider.ANTHROPIC, cipher.seal(id, AiProvider.ANTHROPIC, ProviderKey.of(KEY)),
                keys.changes(id, AiProvider.ANTHROPIC)).orElseThrow();
    }

    private void generate(ApiClient ann, UUID id, int status, String body, String end) throws Exception {
        stub.replies(status, body);
        UUID job = jobs.submit(id, JobKind.GENERATE, GenerationInput.write(
                new PlanRequest(TOPIC, StartingLevel.BEGINNER, "en", PlanCost.FREE_ONLY, null)),
                UUID.randomUUID().toString(), KeySource.OWN, MODEL).job().id();
        Await.until("the job to end", () -> store.find(job).orElseThrow().status().isFinished());
        String seen = ann.get("/api/jobs/" + job).body();
        assertThat(seen).contains(end);
        answers.add(seen);
        answers.add(ann.get("/api/jobs/" + job + "/events").body());
    }

    /** In any of the forms in which text or bytes are commonly written. */
    private static void assertHidden(String where, String text) {
        for (String secret : List.of(MARKER, "marker-of-ours-5c1f")) {
            byte[] bytes = secret.getBytes(StandardCharsets.US_ASCII);
            assertThat(text.contains(secret)).as("%s holds a key", where).isFalse();
            assertThat(text.contains(HexFormat.of().formatHex(bytes))).as("%s holds a key in hex", where).isFalse();
        }
        assertThat(text.contains(Base64.getEncoder().encodeToString(KEY.getBytes(StandardCharsets.US_ASCII))))
                .as("%s holds a key in Base64", where).isFalse();
        for (String secret : List.of(OwnKeySecrets.ONE, OwnKeySecrets.TWO)) {
            assertThat(text.contains(secret)).as("%s holds the secret", where).isFalse();
            assertThat(text.contains(HexFormat.of().formatHex(Base64.getDecoder().decode(secret))))
                    .as("%s holds the secret in hex", where).isFalse();
        }
    }

    @Test
    void aPlanFoundInTheSharedCacheUsesNoKeyAndMakesNoJob() throws Exception {
        ApiClient ann = SignIn.with(port, "ann");
        UUID id = jdbc.sql("SELECT id FROM users WHERE username = 'ann'").query(UUID.class).single();
        stub.replies(200, "{}");
        assertThat(ann.put("/api/me/ai-keys/anthropic", Map.of("key", KEY)).statusCode()).isEqualTo(200);
        stub.received().clear();
        PlanRequest request = new PlanRequest("Learn Rust", StartingLevel.BEGINNER, "en", PlanCost.ANY, null);
        PlanVersions versions = new PlanVersions(MODEL, "generator", "validation", "safety");
        transaction.executeWithoutResult(status -> cache.add(Plans.shareable(request), versions,
                Plans.shareable(Plans.plan())));

        assertThat(ready.find(id, request, false, false, () -> versions)).isInstanceOf(ReadyPlan.Copy.class);

        assertThat(stub.received()).isEmpty();
        assertThat(jdbc.sql("SELECT count(*) FROM generation_jobs").query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM ai_allowances").query(Integer.class).single()).isZero();
    }

    @Test
    void theLogLevelsThatWouldShowRequestsAreHeldEvenIfAllOthersAreRaised() {
        assertThat(logging.getLoggerConfiguration("org.apache.coyote").getConfiguredLevel()).isEqualTo(LogLevel.INFO);
        assertThat(logging.getLoggerConfiguration("org.springframework.ai").getConfiguredLevel())
                .isEqualTo(LogLevel.OFF);
        for (String logger : List.of("org.springframework.web.client",
                "org.springframework.jdbc.core.StatementCreatorUtils", "org.hibernate", "org.postgresql")) {
            assertThat(logging.getLoggerConfiguration(logger).getConfiguredLevel()).as(logger).isEqualTo(LogLevel.INFO);
        }
    }
}
