package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.PostgresContainer;
import com.questengine.TestData;
import com.questengine.blueprint.StartingLevel;
import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelAnswer.Finish;
import com.questengine.planning.ModelAnswer.NotAnswered;
import com.questengine.planning.ModelAnswer.Problem;
import com.questengine.planning.ModelAnswer.Tokens;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Generating a plan with a made-up model, key and safety review (tasks 2.4.4 and 2.4.5). The worker sleeps, and the
 * test does its three steps itself: claim, work, finish.
 */
@SpringBootTest(properties = {"quest-engine.jobs.poll=1h", "quest-engine.jobs.sweep=1h",
        "ANTHROPIC_API_KEY=made-up-key", "GROQ_API_KEY=",
        "quest-engine.ai.model=anthropic/test-model",
        "quest-engine.ai.models[anthropic/test-model].plans-per-month=1000",
        "quest-engine.ai.models[anthropic/test-model].job-input-tokens=45000",
        "quest-engine.ai.models[anthropic/test-model].job-output-tokens=24000",
        "quest-engine.ai.models[anthropic/test-model].input-price=1",
        "quest-engine.ai.models[anthropic/test-model].output-price=10",
        "quest-engine.ai.models[groq/without-a-key].plans-per-month=1000",
        "quest-engine.ai.models[groq/without-a-key].job-input-tokens=45000",
        "quest-engine.ai.models[groq/without-a-key].job-output-tokens=24000",
        "quest-engine.ai.models[groq/without-a-key].input-price=1",
        "quest-engine.ai.models[groq/without-a-key].output-price=10"})
@Import({PostgresContainer.class, GenerateHandlerIT.Beans.class})
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class GenerateHandlerIT {

    private static final String MARKER = "marker-a81e";
    private static final PlanRequest RUST = request("Learn Rust", null);

    @Autowired
    private JobService jobs;
    @Autowired
    private JobStore store;
    @Autowired
    private GenerateHandler handler;
    @Autowired
    private JobSweeper sweeper;
    @Autowired
    private FakeModel model;
    @Autowired
    private FakeSafety safety;
    @Autowired
    private Heard heard;
    @Autowired
    private WrongClock clock;
    @Autowired
    private JdbcClient jdbc;
    private UUID ann;

    /** What is published for the shared cache, and what of it is still true after the commit. */
    static class Heard {

        private final List<PlanGenerated> committed = new CopyOnWriteArrayList<>();
        private volatile int published;
        private volatile boolean broken;

        @EventListener
        void before(PlanGenerated event) {
            published++;
            if (broken) {
                throw new IllegalStateException("The transaction fails after the event");
            }
        }

        @TransactionalEventListener
        void after(PlanGenerated event) {
            committed.add(event);
        }
    }

    /** This instance's clock, which need not agree with the database's. */
    static class WrongClock extends Clock {

        private volatile Duration wrongBy = Duration.ZERO;

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.offset(Clock.system(zone), wrongBy);
        }

        @Override
        public Instant instant() {
            return Instant.now().plus(wrongBy);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Beans {

        @Bean
        @Primary
        FakeModel fakeModel() {
            return new FakeModel();
        }

        @Bean
        @Primary
        FakeSafety fakeSafety() {
            return new FakeSafety();
        }

        @Bean
        Heard heard() {
            return new Heard();
        }

        @Bean
        @Primary
        WrongClock wrongClock() {
            return new WrongClock();
        }
    }

    @BeforeEach
    void account() {
        clear();
        model.reset();
        safety.reset();
        heard.committed.clear();
        heard.published = 0;
        heard.broken = false;
        clock.wrongBy = Duration.ZERO;
        ann = Jobs.user(jdbc, "ann");
    }

    @AfterEach
    void clear() {
        jdbc.sql("UPDATE shedlock SET lock_until = now() AT TIME ZONE 'UTC' WHERE name = 'job-sweeper'").update();
        Jobs.clearJobs(jdbc);
        TestData.truncateRoadmaps(jdbc);
        Jobs.clear(jdbc);
    }

    @Test
    void aPlanBecomesAHiddenPrivateRoadmapOfTheUser() throws Exception {
        assertThat(handler.enabled()).isTrue();
        UUID job = queue(RUST);

        attempt();

        assertThat(job(job)).containsEntry("status", "SUCCEEDED").containsEntry("attempts", 1)
                .containsEntry("plan_source", "GENERATED").containsEntry("preview_state", "OPEN")
                .containsEntry("preview_decided_at", null).containsEntry("enrollment_id", null);
        assertThat(jdbc.sql("SELECT preview_expires_at - preview_at BETWEEN interval '7 days' "
                + "AND interval '7 days 1 second' AND preview_at >= created_at FROM generation_jobs")
                .query(Boolean.class).single()).isTrue();
        assertThat(jdbc.sql("""
                        SELECT r.owner_id, r.title, r.visibility, r.preview, v.created_by, v.origin,
                               r.latest_version_id = v.id AS latest, j.result_version_id = v.id AS result
                        FROM roadmaps r JOIN roadmap_versions v ON v.roadmap_id = r.id CROSS JOIN generation_jobs j
                        """).query().singleRow())
                .containsEntry("owner_id", ann).containsEntry("title", "Learn Rust")
                .containsEntry("visibility", "PRIVATE").containsEntry("preview", true).containsEntry("created_by", "AI")
                .containsEntry("origin", null).containsEntry("latest", true).containsEntry("result", true);
        assertThat(count("nodes")).isEqualTo(10);
        assertThat(count("edges")).isEqualTo(9);
        assertThat(count("node_resources")).isEqualTo(10);
        assertThat(usage()).containsExactly("1 SUCCEEDED 1000 500 0.006000 false");
        Jobs.assertCountersMatchJobs(jdbc);
    }

    @Test
    void theModelIsAskedOnceWithinTheLimitsOfAnAttempt() throws Exception {
        queue(RUST);

        attempt();

        assertThat(model.calls()).singleElement().satisfies(call -> {
            assertThat(call.model()).isEqualTo("anthropic/test-model");
            assertThat(call.maxOutputTokens()).isEqualTo(8000);
            assertThat(call.limit()).isEqualTo(Duration.ofSeconds(60));
            assertThat(call.system()).doesNotContain("rust");
            assertThat(call.user()).contains("learn rust").doesNotContain("previousProblems");
        });
    }

    @Test
    void keysAndXpAreOursWhateverTheModelWrites() throws Exception {
        String theirs = UUID.randomUUID().toString();
        ObjectNode draft = Drafts.valid();
        draft.withArray("edges").removeAll();
        for (int i = 0; i < 10; i++) {
            Drafts.node(draft, i).put("xpValue", 9000).put("xp", 9000).put("id", theirs);
            Drafts.item(draft, i).put("key", theirs).put("checklistKey", theirs);
        }
        Drafts.node(draft, 0).put("key", theirs);
        Drafts.edge(draft, theirs, "step-9");
        for (int i = 1; i < 9; i++) {
            Drafts.edge(draft, "step-" + i, "step-9");
        }
        model.writes(draft.toString());
        queue(RUST);

        attempt();

        assertThat(jdbc.sql("SELECT DISTINCT xp_value FROM nodes").query(Integer.class).list())
                .as("60 minutes").containsExactly(12);
        assertThat(jdbc.sql("SELECT count(DISTINCT node_key) FROM nodes").query(Integer.class).single()).isEqualTo(10);
        assertThat(jdbc.sql("SELECT count(DISTINCT checklist_key) FROM node_checklist_items").query(Integer.class)
                .single()).isEqualTo(10);
        assertThat(jdbc.sql("SELECT id::text FROM nodes UNION SELECT node_key::text FROM nodes UNION "
                        + "SELECT checklist_key::text FROM node_checklist_items UNION "
                        + "SELECT from_node_key::text FROM edges")
                .query(String.class).list()).doesNotContain(theirs);
    }

    @Test
    void aPlanForARequestThatMayBeSharedIsAnnouncedOnceItIsSaved() throws Exception {
        UUID job = queue(RUST);

        attempt();

        assertThat(heard.committed).singleElement().satisfies(event -> {
            assertThat(event.jobId()).isEqualTo(job);
            assertThat(event.request()).isEqualTo(Plans.shareable(RUST));
            assertThat(event.versions().model()).isEqualTo("anthropic/test-model");
            assertThat(event.versions().generator()).isEqualTo("generator-v2");
            assertThat(event.versions().validation()).startsWith("checks-v1-");
            assertThat(event.versions().safety()).isEqualTo("safety-test");
            assertThat(event.approval().covers(event.plan(), event.versions())).isTrue();
        });
    }

    @Test
    void aPlanFromPrivateWordsIsNotAnnounced() throws Exception {
        UUID job = queue(request("Learn Rust", "I have two hours on Sundays"));

        attempt();

        assertThat(job(job)).containsEntry("status", "SUCCEEDED");
        assertThat(model.calls().getFirst().user()).contains("two hours on Sundays");
        assertThat(heard.published).isZero();
    }

    @Test
    void aPlanThatTheReviewDoesNotLetOthersHaveIsAnnouncedWithoutApproval() throws Exception {
        safety.onPlan = new SafetyReview.Allowed(null);
        queue(RUST);

        attempt();

        assertThat(heard.committed).singleElement().satisfies(event -> assertThat(event.approval()).isNull());
    }

    @Test
    void aSaveThatIsRolledBackLeavesNoRoadmapAndAnnouncesNothing() throws Exception {
        heard.broken = true;
        UUID job = queue(RUST);

        assertThatThrownBy(this::attempt).hasMessageContaining("fails after the event");

        assertThat(heard.published).isOne();
        assertThat(heard.committed).isEmpty();
        assertThat(count("roadmaps")).isZero();
        assertThat(count("nodes")).isZero();
        assertThat(job(job)).containsEntry("status", "RUNNING").containsEntry("result_version_id", null);
    }

    @Test
    void theNextAttemptIsToldWhatWasWrongButNotWhatWasWritten(CapturedOutput output) throws Exception {
        ObjectNode draft = Drafts.valid();
        Drafts.node(draft, 3).put("title", MARKER.repeat(20));
        model.writes(draft.toString());
        UUID job = queue(RUST);

        attempt();
        assertThat(job(job)).containsEntry("status", "QUEUED").containsEntry("error_code", null);
        model.writes(Drafts.valid().toString());
        attempt();

        JsonNode told = new ObjectMapper().readTree(model.calls().get(1).user()).get("previousProblems");
        assertThat(told).isEqualTo(new ObjectMapper().readTree("""
                {"stage": "SCHEMA", "problems": [{"code": "TOO_LONG", "at": ["nodes[3].title"], "limit": 120}]}
                """));
        assertThat(job(job)).containsEntry("status", "SUCCEEDED").containsEntry("attempts", 2)
                .containsEntry("retry_errors", null);
        assertThat(usage()).hasSize(2);
        assertThat(output.getAll()).doesNotContain(MARKER);
    }

    @Test
    void threeBadDraftsFailTheJobAndGiveTheAllowanceBack() throws Exception {
        model.writes("no plan at all " + MARKER);
        UUID job = queue(RUST);
        assertThat(reserved()).isOne();

        attempt();
        attempt();
        assertThat(reserved()).isOne();
        attempt();

        assertThat(job(job)).containsEntry("preview_state", null).containsEntry("plan_source", null);
        assertThat(job(job)).containsEntry("status", "FAILED").containsEntry("error_code", "INVALID_OUTPUT")
                .containsEntry("attempts", 3);
        assertThat(job(job).toString()).contains("NOT_JSON").doesNotContain(MARKER);
        assertThat(reserved()).isZero();
        assertThat(model.calls()).hasSize(3);
        assertThat(usage()).hasSize(3).allSatisfy(row -> assertThat(row).endsWith("1000 500 0.006000 false"));
        assertThat(count("roadmaps")).isZero();
        Jobs.assertCountersMatchJobs(jdbc);
    }

    @Test
    void aDraftThatTheSafetyReviewRefusesIsNeverSaved() throws Exception {
        safety.onPlan = new SafetyReview.Refused(List.of("TARGET_OUT_OF_BOUNDS"));
        UUID job = queue(RUST);

        attempt();
        attempt();
        attempt();

        assertThat(job(job)).containsEntry("status", "FAILED").containsEntry("error_code", "PLAN_NOT_ALLOWED");
        assertThat(count("roadmaps")).isZero();
        assertThat(heard.published).isZero();
    }

    @Test
    void aRequestThatTheSafetyReviewRefusesReachesNoModel() throws Exception {
        safety.onRequest = new SafetyReview.Refused(List.of("SELF_HARM"));

        assertFailedWithoutCall("REQUEST_NOT_ALLOWED", queue(RUST));
    }

    @Test
    void whatCannotBeAskedCostsNothing() throws Exception {
        assertFailedWithoutCall("INVALID_INPUT", queue(Jobs.input("{\"goal\": \"chess\"}")));
        assertFailedWithoutCall("INPUT_TOO_LARGE", queue(request("Learn Rust", "\u5b57".repeat(5000))));
        UUID late = queue(RUST);
        secondsLeft(late, 15);
        assertFailedWithoutCall("TIMED_OUT", late);
    }

    @ParameterizedTest
    @ValueSource(ints = {-3600, 0, 3600})
    void theTimeForACallIsTheDatabasesWhateverThisClockSays(int wrongBySeconds) throws Exception {
        clock.wrongBy = Duration.ofSeconds(wrongBySeconds);
        queue(RUST);
        attempt();
        secondsLeft(queue(RUST), 60);
        attempt();
        UUID late = queue(RUST);
        secondsLeft(late, 15);
        attempt();

        assertThat(model.calls()).hasSize(2);
        assertThat(model.calls().get(0).limit()).isEqualTo(Duration.ofSeconds(60));
        assertThat(model.calls().get(1).limit()).isBetween(Duration.ofSeconds(25), Duration.ofSeconds(35));
        assertThat(job(late)).containsEntry("status", "FAILED").containsEntry("error_code", "TIMED_OUT");
    }

    @Test
    void aSafetyReviewThatBreaksDownBeforeTheCallCostsNothing() throws Exception {
        safety.onRequest = null;
        queue(RUST);
        UUID owner = UUID.randomUUID();
        Job job = store.claim(Set.of(JobKind.GENERATE), owner, Duration.ofMinutes(1), 3).orElseThrow();

        assertThatThrownBy(() -> handler.handle(job)).hasMessageContaining("broke down");
        // What the worker makes of an exception.
        store.finish(job.id(), owner, new JobOutcome.Retry("INTERNAL_ERROR", null), 3);

        assertThat(model.calls()).isEmpty();
        assertThat(usage()).containsExactly("1 FAILED 0 0 0.000000 false");
        assertThat(job(job.id())).containsEntry("status", "QUEUED");
    }

    @Test
    void aCallThatBreaksDownKeepsTheEstimate() throws Exception {
        model.will(call -> {
            throw new IllegalStateException("After the request was sent");
        });
        queue(RUST);

        assertThatThrownBy(this::attempt).hasMessageContaining("After the request");

        assertThat(usage()).as("the estimate stays").containsExactly("1 RUNNING null null 0.151000 true");
    }

    /** As after a switch to another provider whose predecessor's key was removed. */
    @Test
    void aJobOfAModelThatCanNoLongerBeCalledFails() throws Exception {
        UUID keyless = queue(RUST);
        jdbc.sql("UPDATE generation_jobs SET model = 'groq/without-a-key'").update();
        assertFailedWithoutCall("MODEL_KEY_MISSING", keyless);

        UUID dropped = queue(RUST);
        jdbc.sql("UPDATE generation_jobs SET model = 'groq/dropped' WHERE id = ?").param(dropped).update();
        attempt();
        assertThat(job(dropped)).containsEntry("status", "FAILED").containsEntry("error_code", "MODEL_NOT_SUPPORTED");
        assertThat(model.calls()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(Problem.class)
    void aCallThatFailedIsTriedAgainOnlyWhereThatCanHelp(Problem problem) throws Exception {
        model.answers(new NotAnswered(problem));
        UUID job = queue(RUST);

        attempt();

        assertThat(job(job)).containsEntry("status", problem.mayPass() ? "QUEUED" : "FAILED")
                .containsEntry("error_code", problem.mayPass() ? null : problem.name());
        assertThat(usage()).as("it stays at the most it may have cost")
                .containsExactly("1 FAILED null null 0.151000 true");
    }

    @ParameterizedTest
    @EnumSource(value = Finish.class, names = "COMPLETE", mode = EnumSource.Mode.EXCLUDE)
    void anAnswerThatIsNotWholeIsNotReadButIsPaidFor(Finish finish) throws Exception {
        // A whole draft, to show that it is not even looked at.
        model.answers(new Answered(finish, Drafts.valid().toString(), new Tokens(1000, 8000)));
        UUID job = queue(RUST);

        attempt();

        assertThat(job(job)).containsEntry("status", finish == Finish.REFUSED ? "FAILED" : "QUEUED")
                .containsEntry("error_code", finish == Finish.REFUSED ? "MODEL_REFUSED" : null);
        assertThat(String.valueOf(job(job).get("retry_errors")).contains("CUT_OFF_BY_LENGTH_LIMIT"))
                .isEqualTo(finish == Finish.TRUNCATED);
        assertThat(usage()).singleElement().asString().endsWith("1000 8000 0.081000 false");
    }

    @Test
    void anAnswerWithoutTokensKeepsTheEstimate() throws Exception {
        model.answers(new Answered(Finish.COMPLETE, Drafts.valid().toString(), null));
        queue(RUST);

        attempt();

        assertThat(usage()).containsExactly("1 SUCCEEDED null null 0.151000 true");
    }

    @Test
    void anAnswerAfterTheDeadlineSavesNothingButIsCounted() throws Exception {
        UUID job = queue(RUST);
        model.will(call -> {
            jdbc.sql("UPDATE generation_jobs SET deadline_at = now() - interval '1 second'").update();
            return new Answered(Finish.COMPLETE, Drafts.valid().toString(), new Tokens(1000, 500));
        });

        assertThat(attempt()).isFalse();
        sweeper.sweep();

        assertThat(job(job)).containsEntry("status", "FAILED").containsEntry("error_code", "TIMED_OUT");
        assertThat(count("roadmaps")).isZero();
        assertThat(heard.published).isZero();
        assertThat(usage()).singleElement().asString().endsWith("1000 500 0.006000 false");
        assertThat(reserved()).isZero();
    }

    private void assertFailedWithoutCall(String code, UUID job) throws Exception {
        attempt();

        assertThat(job(job)).containsEntry("status", "FAILED").containsEntry("error_code", code);
        assertThat(model.calls()).isEmpty();
        assertThat(jdbc.sql("SELECT tokens_in + tokens_out + cost FROM ai_usage WHERE job_id = ?").param(job)
                .query(BigDecimal.class).single()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(reserved()).isZero();
    }

    /** What the worker does with the oldest job. False if the outcome came too late. */
    private boolean attempt() throws Exception {
        UUID owner = UUID.randomUUID();
        Job job = store.claim(Set.of(JobKind.GENERATE), owner, Duration.ofMinutes(1), 3).orElseThrow();
        return store.finish(job.id(), owner, handler.handle(job), 3);
    }

    private void secondsLeft(UUID job, int seconds) {
        jdbc.sql("UPDATE generation_jobs SET deadline_at = now() + make_interval(secs => ?) WHERE id = ?")
                .params(seconds, job).update();
    }

    private UUID queue(PlanRequest request) {
        return queue(GenerationInput.write(request));
    }

    private UUID queue(JsonNode input) {
        return jobs.submit(ann, JobKind.GENERATE, input, UUID.randomUUID().toString()).job().id();
    }

    private static PlanRequest request(String topic, String freeText) {
        return new PlanRequest(topic, StartingLevel.BEGINNER, "en", PlanCost.FREE_ONLY, freeText);
    }

    private Map<String, Object> job(UUID id) {
        return jdbc.sql("SELECT * FROM generation_jobs WHERE id = ?").param(id).query().singleRow();
    }

    /** Each attempt: number, outcome, tokens in and out, cost, and whether the cost is estimated. */
    private List<String> usage() {
        return jdbc.sql("SELECT attempt, outcome, tokens_in, tokens_out, cost, estimated FROM ai_usage "
                        + "ORDER BY attempt")
                .query((row, n) -> row.getInt(1) + " " + row.getString(2) + " " + row.getString(3) + " "
                        + row.getString(4) + " " + row.getBigDecimal(5) + " " + row.getBoolean(6))
                .list();
    }

    private int reserved() {
        return jdbc.sql("SELECT coalesce(sum(reserved), 0) FROM ai_allowances").query(Integer.class).single();
    }

    private int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }
}
