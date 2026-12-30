package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.planning.GeneratorPrompt.Prompt;
import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelAnswer.Finish;
import com.questengine.planning.ModelAnswer.NotAnswered;
import com.questengine.planning.ModelAnswer.Problem;
import com.questengine.planning.ModelAnswer.Tokens;
import com.questengine.planning.ModelCalls.Attempt;
import com.questengine.planning.ModelCalls.CallFailedException;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The calls of one attempt and what is recorded of them (task 2.5.2), without the generation that makes them. */
@SpringBootTest(properties = {"quest-engine.jobs.poll=1h", "quest-engine.jobs.sweep=1h",
        "ANTHROPIC_API_KEY=made-up-key",
        "quest-engine.ai.model=anthropic/test-model",
        "quest-engine.ai.models[anthropic/test-model].plans-per-month=1000",
        "quest-engine.ai.models[anthropic/test-model].job-input-tokens=45000",
        "quest-engine.ai.models[anthropic/test-model].job-output-tokens=24000",
        "quest-engine.ai.models[anthropic/test-model].input-price=1",
        "quest-engine.ai.models[anthropic/test-model].output-price=10"})
@Import({PostgresContainer.class, ModelCallsIT.Beans.class})
class ModelCallsIT {

    private static final String AT_ITS_MOST = "null null 0.151000 true";
    private static final Prompt PROMPT = new Prompt("rules", "{}", "{}");

    @Autowired
    private ModelCalls calls;
    @Autowired
    private JobService jobs;
    @Autowired
    private JobStore store;
    @Autowired
    private FakeModel model;
    @Autowired
    private JdbcClient jdbc;
    private Job job;

    @TestConfiguration(proxyBeanMethods = false)
    static class Beans {

        @Bean
        @Primary
        FakeModel fakeModel() {
            return new FakeModel();
        }
    }

    @BeforeEach
    void aClaimedJob() {
        Jobs.clear(jdbc);
        model.reset();
        jobs.submit(Jobs.user(jdbc, "ann"), JobKind.GENERATE, Jobs.input("{}"), "k");
        job = store.claim(Set.of(JobKind.GENERATE), UUID.randomUUID(), Duration.ofMinutes(1), 3).orElseThrow();
    }

    @AfterEach
    void clear() {
        Jobs.clear(jdbc);
    }

    @Test
    void theTokensOfAllCallsAreRecordedAsOneSumAtTheEnd() throws Exception {
        try (Attempt attempt = calls.begin(job)) {
            for (ModelStep step : ModelStep.values()) {
                attempt.ask(step, PROMPT);
                assertThat(usage()).as("a crash now must not make it look cheap").isEqualTo(AT_ITS_MOST);
            }
        }

        assertThat(usage()).isEqualTo("3000 1500 0.018000 false");
        assertThat(model.calls()).extracting(ModelClient.ModelCall::maxOutputTokens).containsExactly(400, 8000, 600);
        assertThat(model.calls()).extracting(call -> call.limit().toSeconds()).containsExactly(15L, 60L, 15L);
    }

    @Test
    void oneCallWithUnknownTokensKeepsTheWholeEstimate() throws Exception {
        for (ModelStep unknown : ModelStep.values()) {
            try (Attempt attempt = calls.begin(job)) {
                for (ModelStep step : ModelStep.values()) {
                    model.answers(new Answered(Finish.COMPLETE, "", step == unknown ? null : new Tokens(10, 10)));
                    attempt.ask(step, PROMPT);
                }
            }
            assertThat(usage()).as("%s", unknown).isEqualTo(AT_ITS_MOST);
        }
    }

    @Test
    void aCallThatIsNotAnsweredCostsNothingOnlyIfTheProviderSaysSo() throws Exception {
        try (Attempt attempt = calls.begin(job)) {
            attempt.ask(ModelStep.REQUEST_CHECK, PROMPT);
            model.answers(new NotAnswered(Problem.MODEL_TIMEOUT));
            assertThatThrownBy(() -> attempt.ask(ModelStep.DRAFT, PROMPT)).isInstanceOf(CallFailedException.class);
        }
        assertThat(usage()).isEqualTo(AT_ITS_MOST);

        model.writes("");
        try (Attempt attempt = calls.begin(job)) {
            attempt.ask(ModelStep.REQUEST_CHECK, PROMPT);
            model.answers(new NotAnswered(Problem.MODEL_BUSY, true, null));
            assertThatThrownBy(() -> attempt.ask(ModelStep.DRAFT, PROMPT)).isInstanceOf(CallFailedException.class);
        }
        assertThat(usage()).isEqualTo("1000 500 0.006000 false");
    }

    @Test
    void aCallThatBreaksDownKeepsTheEstimateWhateverWentBefore() {
        assertThatThrownBy(() -> {
            try (Attempt attempt = calls.begin(job)) {
                attempt.ask(ModelStep.REQUEST_CHECK, PROMPT);
                model.will(call -> {
                    throw new InterruptedException();
                });
                attempt.ask(ModelStep.DRAFT, PROMPT);
            }
        }).isInstanceOf(InterruptedException.class);

        assertThat(usage()).isEqualTo(AT_ITS_MOST);
    }

    @Test
    void noCallThatWasNotPaidForInAdvanceIsMade() throws Exception {
        try (Attempt attempt = calls.begin(job)) {
            attempt.ask(ModelStep.REQUEST_CHECK, PROMPT);
            assertThatThrownBy(() -> attempt.ask(ModelStep.REQUEST_CHECK, PROMPT))
                    .isInstanceOf(IllegalStateException.class);
            Prompt tooLong = new Prompt("x".repeat(attempt.room(ModelStep.DRAFT)), "", "");
            assertThatThrownBy(() -> attempt.ask(ModelStep.DRAFT, tooLong)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageNotContaining("xx");
        }
        assertThat(model.calls()).hasSize(1);
        assertThat(usage()).isEqualTo("1000 500 0.006000 false");
    }

    /** Between two calls too: the deadline is asked for again before each. */
    @Test
    void noCallIsMadeForWhichThereIsNoTime() throws Exception {
        try (Attempt attempt = calls.begin(job)) {
            attempt.ask(ModelStep.REQUEST_CHECK, PROMPT);
            attempt.ask(ModelStep.DRAFT, PROMPT);
            jdbc.sql("UPDATE generation_jobs SET deadline_at = now() + interval '12 seconds'").update();
            assertThat(failure(attempt, ModelStep.DRAFT_CHECK)).isEqualTo(new JobOutcome.Failed("TIMED_OUT", null));
        }
        assertThat(model.calls()).hasSize(2);
        assertThat(usage()).isEqualTo("2000 1000 0.012000 false");
    }

    private static JobOutcome failure(Attempt attempt, ModelStep step) throws InterruptedException {
        try {
            attempt.ask(step, PROMPT);
            throw new AssertionError("The call was made");
        } catch (CallFailedException ex) {
            return ex.outcome();
        }
    }

    /** Tokens in and out, cost, and whether the cost is estimated. */
    private String usage() {
        List<String> rows = jdbc.sql("SELECT tokens_in, tokens_out, cost, estimated FROM ai_usage")
                .query((row, n) -> row.getString(1) + " " + row.getString(2) + " " + row.getBigDecimal(3) + " "
                        + row.getBoolean(4))
                .list();
        assertThat(rows).hasSize(1);
        return rows.getFirst();
    }
}
