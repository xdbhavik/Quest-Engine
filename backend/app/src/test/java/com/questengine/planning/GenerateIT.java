package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static com.questengine.ApiClient.body;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.ApiClient;
import com.questengine.blueprint.CuratedRoadmaps;
import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** Asking for a plan: what there is already costs nothing, and a job is made and paid for once (task 2.6.1). */
@TestPropertySource(properties = {"quest-engine.rate-limits.generation.per-user.requests=30",
        "quest-engine.rate-limits.generation.per-ip.requests=1000"})
class GenerateIT extends ReviewedJobs {

    private static final String MODEL = "anthropic/test-model";
    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    @TempDir
    private Path temporary;
    @Autowired
    private ApplicationContext context;
    @Autowired
    private TransactionTemplate transaction;
    @Autowired
    private PlanCache cache;
    @Autowired
    private CurrentVersions versions;
    private ApiClient bob;

    @BeforeEach
    void bob() throws Exception {
        bob = signIn("bob");
        model.will(Findings.replies(Findings.CLEAR, Drafts.valid().toString(), Findings.CLEAR));
    }

    @Test
    void aRequestBecomesAJobAndItsPlanCanBeAccepted() throws Exception {
        LocalDate target = TODAY.plusDays(77);
        Map<String, Object> ask = ask(Map.of("topic", "  Learn   Rust ", "wishes", "Only evenings", "dailyMinutes", 47,
                "targetDate", target.toString()));

        HttpResponse<String> response = generate(bob, ask);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        assertThat(body(response).fieldNames()).toIterable().containsExactly("jobId");
        UUID job = UUID.fromString(body(response).get("jobId").asText());
        assertThat(body(bob.get("/api/jobs/" + job)).get("status").asText()).isEqualTo("QUEUED");
        assertThat(count("ai_allowances WHERE reserved = 1")).isOne();
        attempt();
        // The schedule and the choices beside it are for the preview only.
        assertThat(model.calls()).hasSize(3).allSatisfy(call -> assertThat(call.system() + call.user())
                .doesNotContain("schedule", "dailyMinutes", "targetDate", target.toString(), "47", "templateDeclined"));
        assertThat(model.calls().get(1).user()).contains("Learn   Rust", "Only evenings");
        JsonNode preview = body(bob.get("/api/jobs/" + job + "/preview"));
        assertThat(preview.get("title").asText()).as("without the spaces around it").isEqualTo("Learn   Rust");
        assertThat(preview.at("/schedule/dailyMinutes").asInt()).isEqualTo(47);
        assertThat(preview.at("/schedule/targetDate").asText()).isEqualTo(target.toString());
        assertThat(bob.post("/api/jobs/" + job + "/accept", Map.of()).statusCode()).isEqualTo(201);
        Jobs.assertCountersMatchJobs(jdbc);
    }

    @Test
    void simultaneousRepeatsMakeOneJobAndOneCharge() throws Exception {
        Map<String, Object> ask = ask(Map.of());
        List<Callable<HttpResponse<String>>> requests = Stream.generate(() -> again(bob)).limit(20)
                .<Callable<HttpResponse<String>>>map(client -> () -> generate(client, ask)).toList();

        List<HttpResponse<String>> answers = together(requests);

        assertThat(answers).extracting(HttpResponse::statusCode).containsOnly(202);
        assertThat(answers).extracting(HttpResponse::body).containsOnly(answers.getFirst().body());
        assertThat(count("generation_jobs")).isOne();
        assertThat(reserved()).isOne();
    }

    @Test
    void simultaneousRepeatsMakeOneCopyOfASharedPlan() throws Exception {
        share("Learn Rust");
        Map<String, Object> ask = ask(Map.of());

        List<HttpResponse<String>> answers = together(Stream.generate(() -> again(bob)).limit(20)
                .<Callable<HttpResponse<String>>>map(client -> () -> generate(client, ask)).toList());

        assertThat(answers).extracting(HttpResponse::statusCode).containsOnly(202);
        assertThat(answers).extracting(HttpResponse::body).containsOnly(answers.getFirst().body());
        assertThat(count("generation_jobs")).isOne();
        assertThat(count("roadmaps")).isOne();
        assertThat(count("cache_events WHERE kind = 'SERVED'")).isOne();
    }

    /** Whatever has happened to the job and to the date meanwhile. */
    @Test
    void aLateRepeatGetsTheSameJob() throws Exception {
        Map<String, Object> ask = ask(Map.of("targetDate", TODAY.plusDays(1).toString()));
        String first = generate(bob, ask).body();
        attempt();
        assertThat(bob.post("/api/jobs/" + jobId(first) + "/reject", null).statusCode()).isEqualTo(204);
        jdbc.sql("UPDATE generation_jobs SET input_json = jsonb_set(input_json, '{schedule,targetDate}', "
                + "'\"2020-01-01\"')").update();
        ask.put("targetDate", "2020-01-01");

        HttpResponse<String> repeat = generate(bob, ask);

        assertThat(repeat.statusCode()).isEqualTo(202);
        assertThat(repeat.body()).isEqualTo(first);
        assertThat(count("generation_jobs")).isOne();
    }

    static Stream<Map<String, Object>> otherRequests() {
        return Stream.of(Map.of("topic", "Learn Go"), Map.of("level", "ADVANCED"), Map.of("cost", "ANY"),
                Map.of("language", "de"), Map.of("wishes", "Only evenings"), Map.of("dailyMinutes", 20),
                Map.of("targetDate", TODAY.plusDays(9).toString()), Map.of("keySource", "OWN", "model", MODEL),
                Map.of("templateDeclined", true), Map.of("newPlan", true));
    }

    @ParameterizedTest
    @MethodSource("otherRequests")
    void theSameKeyForAnotherRequestIsRefused(Map<String, Object> other) throws Exception {
        Map<String, Object> ask = ask(Map.of());
        generate(bob, ask);
        ask.putAll(other);

        assertError(generate(bob, ask), 409, "CONFLICT");

        assertThat(count("generation_jobs")).isOne();
        assertThat(reserved()).isOne();
    }

    @Test
    void aUsedKeyIsRefusedEvenIfThereIsAPlanForTheOtherRequest() throws Exception {
        UUID template = CuratedRoadmaps.load(context, temporary, "rust");
        share("Learn Go");
        Map<String, Object> ask = ask(Map.of("topic", "Learn Haskell"));
        generate(bob, ask);
        ask.put("topic", "Learn Rust");
        assertError(generate(bob, ask), 409, "CONFLICT");
        ask.put("topic", "Learn Go");
        assertError(generate(bob, ask), 409, "CONFLICT");

        assertThat(count("roadmaps")).as("the catalog's only").isOne();
        assertThat(template).isNotNull();
    }

    @Test
    void anotherUsersKeyIsNotTheirs() throws Exception {
        Map<String, Object> ask = ask(Map.of());
        String bobs = generate(bob, ask).body();

        assertThat(generate(signIn("eve"), ask).body()).isNotEqualTo(bobs);
    }

    @Test
    void theCatalogComesFirstCostsNothingAndCanBeDeclined() throws Exception {
        UUID template = CuratedRoadmaps.load(context, temporary, "rust");
        share("Learn Rust");
        Map<String, Object> ask = ask(Map.of());

        for (int i = 0; i < 2; i++) {
            HttpResponse<String> response = generate(bob, ask);
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(body(response).fieldNames()).toIterable().containsExactly("roadmapId");
            assertThat(body(response).get("roadmapId").asText()).isEqualTo(template.toString());
        }
        assertThat(count("roadmaps")).as("nothing is stored").isOne();
        assertThat(count("generation_jobs")).isZero();
        assertFree();

        ask.put("templateDeclined", true);
        HttpResponse<String> declined = generate(bob, ask);
        assertThat(declined.statusCode()).isEqualTo(202);
        assertThat(job(jobId(declined.body()))).containsEntry("plan_source", "CACHED");
    }

    /** It behaves as a finished job in everything, and costs nothing. */
    @ParameterizedTest
    @CsvSource({"OURS,", "OWN,anthropic/test-model"})
    void aSharedPlanIsAFinishedJobThatCostsNothing(String source, String chosen) throws Exception {
        share("Learn Rust");
        Map<String, Object> ask = ask(Map.of("topic", "Learn RUST", "keySource", source, "dailyMinutes", 25));
        ask.put("model", chosen);

        HttpResponse<String> response = generate(bob, ask);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        UUID job = jobId(response.body());
        assertThat(job(job)).containsEntry("status", "SUCCEEDED").containsEntry("plan_source", "CACHED")
                .containsEntry("preview_state", "OPEN").containsEntry("attempts", 0)
                .containsEntry("allowance_id", null).containsEntry("key_source", source);
        assertFree();
        assertThat(store.claim(Set.of(JobKind.GENERATE), UUID.randomUUID(), Duration.ofMinutes(1), 3))
                .as("no worker sees it").isEmpty();
        assertThat(jdbc.sql("SELECT roadmap_id IS NOT NULL FROM cache_events WHERE kind = 'SERVED'")
                .query(Boolean.class).single()).isTrue();
        assertThat(bob.get("/api/jobs/" + job + "/events").body()).contains("SUCCEEDED").contains("OPEN");
        JsonNode preview = body(bob.get("/api/jobs/" + job + "/preview"));
        assertThat(preview.get("title").asText()).isEqualTo("Learn RUST");
        assertThat(preview.at("/schedule/dailyMinutes").asInt()).isEqualTo(25);
        String enrollment = body(bob.post("/api/jobs/" + job + "/accept", Map.of("dailyMinutes", 25)))
                .get("enrollmentId").asText();
        assertThat(body(bob.get("/api/enrollments/" + enrollment)).get("planSource").asText()).isEqualTo("CACHED");
        assertFree();
    }

    @Test
    void sharedPlansDoNotCountAsPlansWithAnOwnKey() throws Exception {
        share("Learn Rust");
        saveKey(id("bob"), "key-of-bob");
        for (int i = 0; i < 12; i++) {
            assertThat(generate(bob, ask(Map.of("keySource", "OWN", "model", MODEL))).statusCode()).isEqualTo(202);
        }

        HttpResponse<String> made = generate(bob, ask(Map.of("keySource", "OWN", "model", MODEL, "newPlan", true)));

        assertThat(made.statusCode()).as(made.body()).isEqualTo(202);
        assertThat(job(jobId(made.body()))).containsEntry("status", "QUEUED");
        assertError(generate(bob, ask(Map.of("keySource", "OWN", "model", MODEL, "newPlan", true))), 409,
                "OWN_KEY_BUSY");
    }

    static Stream<Arguments> requestsWithoutASharedPlan() {
        return Stream.of(Arguments.of("another level", Map.of("level", "INTERMEDIATE")),
                Arguments.of("another cost", Map.of("cost", "ANY")),
                Arguments.of("another language", Map.of("language", "en-GB")),
                Arguments.of("wishes", Map.of("wishes", "Only evenings")),
                Arguments.of("a plan of their own", Map.of("newPlan", true)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("requestsWithoutASharedPlan")
    void aRequestThatDiffersGetsAPlanOfItsOwn(String name, Map<String, Object> other) throws Exception {
        share("Learn Rust");

        UUID job = jobId(generate(bob, ask(other)).body());

        assertThat(job(job)).containsEntry("status", "QUEUED").containsEntry("plan_source", null);
        assertThat(reserved()).isOne();
        assertThat(count("cache_events WHERE kind = 'SERVED'")).isZero();
    }

    @Test
    void aPlanFromAnotherSafetyVersionOrModelIsNotServed() throws Exception {
        share("Learn Rust");
        jdbc.sql("UPDATE plan_cache SET safety_version = 'safety-v0-older'").update();
        assertThat(job(jobId(generate(bob, ask(Map.of())).body()))).containsEntry("status", "QUEUED");
        jdbc.sql("DELETE FROM plan_cache").update();
        share("Learn Go");
        jdbc.sql("UPDATE plan_cache SET model = 'anthropic/older'").update();

        assertThat(job(jobId(generate(bob, ask(Map.of("topic", "Learn Go"))).body())))
                .containsEntry("status", "QUEUED");
    }

    @Test
    void anOwnKeyIsNeverReplacedByOurs() throws Exception {
        assertError(generate(bob, ask(Map.of("keySource", "OWN", "model", MODEL))), 409, "OWN_KEY_MISSING");
        assertError(generate(bob, ask(Map.of("keySource", "OWN"))), 400, "MODEL_NOT_SUPPORTED");
        assertError(generate(bob, ask(Map.of("keySource", "OWN", "model", "groq/other"))), 400,
                "MODEL_NOT_SUPPORTED");
        assertThat(count("generation_jobs")).isZero();
        assertFree();
        saveKey(id("bob"), "key-of-bob");

        UUID job = jobId(generate(bob, ask(Map.of("keySource", "OWN", "model", MODEL))).body());

        assertThat(job(job)).containsEntry("key_source", "OWN").containsEntry("allowance_id", null);
        attempt();
        assertThat(model.keys()).containsOnly("key-of-bob");
    }

    @Test
    void aSpentAllowanceRefusesAndLeavesNothingButSharedPlansStillWork() throws Exception {
        generate(bob, ask(Map.of()));
        jdbc.sql("UPDATE ai_allowances SET used = 999").update();

        assertError(generate(bob, ask(Map.of("topic", "Learn Go"))), 429, "ALLOWANCE_EXHAUSTED");
        assertThat(count("generation_jobs")).isOne();
        share("Learn Go");
        assertThat(generate(bob, ask(Map.of("topic", "Learn Go"))).statusCode()).isEqualTo(202);
    }

    @Test
    void theRateLimitIsCountedFirstAlsoForRepeats() throws Exception {
        Map<String, Object> ask = ask(Map.of());
        for (int i = 0; i < 30; i++) {
            assertThat(generate(bob, ask).statusCode()).isEqualTo(202);
        }

        JsonNode refused = assertError(generate(bob, ask), 429, "TOO_MANY_REQUESTS");

        assertThat(refused.at("/details/retryAfterSeconds").asInt()).isBetween(1, 3600);
        assertThat(count("generation_jobs")).isOne();
    }

    static Stream<Arguments> invalidRequests() {
        String word = "x".repeat(10) + " ";
        return Stream.of(Arguments.of("requestKey", null), Arguments.of("requestKey", ""),
                Arguments.of("requestKey", "a b"), Arguments.of("requestKey", "k".repeat(129)),
                Arguments.of("topic", null), Arguments.of("topic", " \t "), Arguments.of("topic", word.repeat(12)),
                Arguments.of("level", null), Arguments.of("cost", null), Arguments.of("keySource", null),
                Arguments.of("language", "english"), Arguments.of("language", "en" + "-aaaaaaaa".repeat(4000)),
                Arguments.of("wishes", word.repeat(46)), Arguments.of("dailyMinutes", 0),
                Arguments.of("dailyMinutes", 1441), Arguments.of("targetDate", TODAY.minusDays(2).toString()),
                Arguments.of("targetDate", TODAY.plusYears(11).toString()), Arguments.of("model", "a model"),
                Arguments.of("model", "m".repeat(101)));
    }

    @ParameterizedTest
    @MethodSource("invalidRequests")
    void anInvalidFieldIsNamedAndNothingIsMade(String field, Object value) throws Exception {
        Map<String, Object> ask = ask(Map.of());
        ask.put(field, value);

        JsonNode error = assertError(generate(bob, ask), 400, "VALIDATION_FAILED");

        assertThat(error.at("/details/fields/0/field").asText()).isEqualTo(field);
        assertThat(count("generation_jobs")).isZero();
        assertThat(count("ai_allowances")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"level\":\"EXPERT\"}", "{\"unknown\":1}", "[]", "{"})
    void aBodyThatCannotBeReadIsRefused(String body) throws Exception {
        assertError(bob.post("/api/roadmaps/generate", body), 400, "MALFORMED_JSON");
    }

    @Test
    void blankWishesAreNoneSoThePlanMayBeShared() throws Exception {
        share("Learn Rust");

        assertThat(job(jobId(generate(bob, ask(Map.of("wishes", " \n "))).body())))
                .containsEntry("plan_source", "CACHED");
    }

    @Test
    void onlySomeoneWhoIsSignedInCanAsk() throws Exception {
        assertError(new ApiClient(port).post("/api/roadmaps/generate", ask(Map.of())), 401, "UNAUTHORIZED");
        assertError(bob.send("POST", "/api/roadmaps/generate", ask(Map.of()), Map.of()), 403, "FORBIDDEN");
        assertThat(count("generation_jobs")).isZero();
    }

    /** Answer 6 of the approved plan: before accepting it, as well as after. */
    @Test
    void aSharedPlanCanBeReportedWhileItIsAPreview() throws Exception {
        share("Learn Rust");
        UUID job = jobId(generate(bob, ask(Map.of())).body());
        String roadmap = body(bob.get("/api/jobs/" + job + "/preview")).get("roadmapId").asText();
        String path = "/api/roadmaps/" + roadmap + "/cache-report";
        ApiClient eve = signIn("eve");
        assertError(eve.post(path, null), 404, "NOT_FOUND");
        assertThat(count("plan_cache WHERE state = 'ACTIVE'")).isOne();

        assertThat(bob.post(path, null).statusCode()).isEqualTo(204);
        assertThat(bob.post(path, null).statusCode()).as("again").isEqualTo(204);

        assertThat(count("plan_cache WHERE state = 'ACTIVE'")).isZero();
        assertThat(count("cache_events WHERE kind = 'REPORTED'")).isOne();
        assertThat(job(jobId(generate(eve, ask(Map.of())).body()))).containsEntry("status", "QUEUED");
        assertThat(bob.get("/api/jobs/" + job + "/preview").statusCode()).as("the copy stays").isEqualTo(200);
        assertThat(bob.post("/api/jobs/" + job + "/reject", null).statusCode()).isEqualTo(204);
        assertThat(count("cache_events WHERE kind = 'REPORTED'")).as("and the report counts").isOne();
    }

    @Test
    void aPlanThatWasMadeForTheUserCannotBeReported() throws Exception {
        UUID job = preview("bob", new AskedSchedule(null, null));
        String roadmap = body(bob.get("/api/jobs/" + job + "/preview")).get("roadmapId").asText();

        assertError(bob.post("/api/roadmaps/" + roadmap + "/cache-report", null), 409, "CONFLICT");
    }

    /** No call, no usage, no allowance and no spending. */
    private void assertFree() {
        assertThat(model.calls()).isEmpty();
        assertThat(count("ai_usage")).isZero();
        assertThat(reserved()).isZero();
        assertThat(jdbc.sql("SELECT coalesce(sum(used), 0) FROM ai_allowances").query(Integer.class).single())
                .isZero();
        assertThat(jdbc.sql("SELECT coalesce(sum(attempt_cost_max), 0) FROM generation_jobs WHERE key_source = 'OURS'")
                .query(BigDecimal.class).single()).isZero();
    }

    /** A plan by another user, for a beginner's free English request. */
    private void share(String topic) {
        transaction.executeWithoutResult(status -> assertThat(cache.add(Plans.shareable(request(topic, null)),
                versions.of(MODEL).orElseThrow(), Plans.shareable(Plans.plan()))).isPresent());
    }

    private static UUID jobId(String answer) throws Exception {
        return UUID.fromString(new ObjectMapper().readTree(answer).get("jobId").asText());
    }

    private static Map<String, Object> ask(Map<String, Object> more) {
        Map<String, Object> ask = new HashMap<>(Map.of("requestKey", UUID.randomUUID().toString(), "topic",
                "Learn Rust", "level", "BEGINNER", "cost", "FREE_ONLY", "language", "en", "keySource", "OURS"));
        ask.putAll(more);
        return ask;
    }

    private static HttpResponse<String> generate(ApiClient client, Map<String, Object> ask) throws Exception {
        return client.post("/api/roadmaps/generate", ask);
    }
}
