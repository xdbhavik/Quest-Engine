package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.PostgresContainer;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Ai;
import com.questengine.shared.config.QuestEngineProperties.Model;
import com.questengine.shared.error.ApiException;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What all users together may spend in a day. An attempt costs at most 1 dollar here, its draft and two safety checks
 * together, and a job 3, so the limit has room for three jobs. No handler exists, so the test is the only worker.
 */
@SpringBootTest(properties = {"quest-engine.jobs.sweep=1h", "quest-engine.ai.daily-spend-limit=10",
        "quest-engine.ai.models.[anthropic/placeholder-model].job-input-tokens=1362000",
        "quest-engine.ai.models.[anthropic/placeholder-model].job-output-tokens=1497000",
        "quest-engine.ai.models.[anthropic/placeholder-model].input-price=1",
        "quest-engine.ai.models.[anthropic/placeholder-model].output-price=1"})
@Import(PostgresContainer.class)
@ExtendWith(OutputCaptureExtension.class)
class SpendLimitIT {

    @Autowired
    private JobService jobs;
    @Autowired
    private JobStore store;
    @Autowired
    private Allowances allowances;
    @Autowired
    private AiUsage usage;
    @Autowired
    private QuestEngineProperties properties;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private EntityManager entities;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private TransactionTemplate transaction;
    private UUID ann;

    @BeforeEach
    void account() {
        Jobs.clear(jdbc);
        ann = Jobs.user(jdbc, "ann");
    }

    @AfterEach
    void clear() {
        Jobs.assertCountersMatchJobs(jdbc);
        Jobs.clear(jdbc);
    }

    @Test
    void openJobsCountAtTheMostTheyMayCostAndARefusalLeavesNothing(CapturedOutput output) {
        fill();

        assertUnavailable(() -> submit(ann, "k4"));

        assertThat(jdbc.sql("SELECT count(*) FROM generation_jobs").query(Integer.class).single()).isEqualTo(3);
        assertThat(jdbc.sql("SELECT reserved FROM ai_allowances").query(Integer.class).single()).isEqualTo(3);
        assertThat(output.getAll()).contains("could cost 12.000000 of a limit of 10 US dollars");
        // A repeat starts nothing new.
        assertThat(submit(ann, "fill 3").created()).isFalse();
        // It is one limit for everybody.
        assertUnavailable(() -> submit(Jobs.user(jdbc, "bob"), "k1"));
    }

    @Test
    void aClaimOrARetryDoesNotChangeWhatAJobMayCost() {
        submit(ann, "k1");
        submit(ann, "k2");
        for (int attempt = 0; attempt < 2; attempt++) {
            Job job = claim();
            store.finish(job.id(), job.leaseOwner(), new JobOutcome.Retry("X", null), 3);
        }
        claim();

        submit(ann, "k3");
        assertUnavailable(() -> submit(ann, "k4"));
    }

    @Test
    void whatAFinishedJobDidNotSpendIsFreeAgain() {
        fill();
        Job job = claim();
        usage.report(job, 100_000, 100_000);
        store.finish(job.id(), job.leaseOwner(), new JobOutcome.Succeeded(null), 3);

        // 0.2 spent and 6 still possible.
        submit(ann, "k4");
        assertUnavailable(() -> submit(ann, "k5"));
    }

    @Test
    void anAttemptWhoseTokensAreUnknownCountsAtItsMost() {
        for (int i = 0; i < 8; i++) {
            submit(ann, "k" + i);
            Job job = claim();
            store.finish(job.id(), job.leaseOwner(), new JobOutcome.Failed("REFUSED", null), 3);
        }

        // 8 dollars, for all anyone knows, though every unit of the allowance was given back.
        assertUnavailable(() -> submit(ann, "more"));
    }

    @Test
    void yesterdaysSpendingDoesNotCountButYesterdaysOpenJobsDo() {
        for (int i = 0; i < 8; i++) {
            submit(ann, "k" + i);
            Job job = claim();
            store.finish(job.id(), job.leaseOwner(), new JobOutcome.Failed("REFUSED", null), 3);
        }
        jdbc.sql("UPDATE ai_usage SET created_at = date_trunc('day', now() AT TIME ZONE 'UTC') AT TIME ZONE 'UTC' "
                + "- interval '1 millisecond'").update();

        fill();
        jdbc.sql("UPDATE generation_jobs SET created_at = created_at - interval '1 day'").update();
        assertUnavailable(() -> submit(ann, "more"));
    }

    @Test
    void simultaneousRequestsNeverTakeMoreThanIsLeft() throws Exception {
        List<UUID> users = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            users.add(Jobs.user(jdbc, "user" + i));
        }
        CountDownLatch start = new CountDownLatch(1);
        List<Object> results = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(20)) {
            List<Future<Object>> calls = users.stream().map(user -> threads.submit(() -> {
                start.await();
                try {
                    return (Object) submit(user, "k");
                } catch (RuntimeException ex) {
                    return ex;
                }
            })).toList();
            start.countDown();
            for (Future<Object> call : calls) {
                results.add(call.get(30, TimeUnit.SECONDS));
            }
        }

        assertThat(results).filteredOn(JobService.Submission.class::isInstance).hasSize(3);
        assertThat(results).filteredOn(ApiException.class::isInstance).hasSize(17)
                .allSatisfy(ex -> assertThat(((ApiException) ex).error().code()).isEqualTo("GENERATION_UNAVAILABLE"));
        assertThat(jdbc.sql("SELECT count(*) FROM generation_jobs").query(Integer.class).single()).isEqualTo(3);
    }

    @Test
    void limitsChangeWithTheSettingsAlone() {
        submit(ann, "k1");
        submit(ann, "k2");

        JobService stopped = with(BigDecimal.ZERO, 100);
        assertUnavailable(() -> submit(stopped, "k3"));
        JobService fewer = with(BigDecimal.valueOf(100), 1);
        assertThatThrownBy(() -> submit(fewer, "k3")).isInstanceOfSatisfying(ApiException.class,
                ex -> assertThat(ex.error().code()).isEqualTo("ALLOWANCE_EXHAUSTED"));
        JobService more = with(BigDecimal.valueOf(100), 5);
        for (int i = 3; i <= 5; i++) {
            assertThat(submit(more, "k" + i).created()).isTrue();
        }
        assertThatThrownBy(() -> submit(more, "k6")).isInstanceOf(ApiException.class);
    }

    /** A restart can bring higher limits or prices while a job is queued. Lower ones change nothing. */
    @Test
    void anAttemptCountsAtTheHigherOfTheMostWhenQueuedAndTheMostWhenClaimed() {
        submit(ann, "k1");

        // Twice the price, so at most 2 dollars for this attempt and each of the two that are left.
        Job first = claimAfterRestart(new BigDecimal("2"));
        assertThat(jdbc.sql("SELECT cost FROM ai_usage").query(BigDecimal.class).single()).isEqualByComparingTo("2");
        submit(ann, "k2");
        // 6 and 3 so far, and 3 more would pass the limit of 10, though 3 jobs at the old price would not.
        assertUnavailable(() -> submit(ann, "k3"));

        store.finish(first.id(), first.leaseOwner(), new JobOutcome.Retry("X", null), 3);
        claimAfterRestart(new BigDecimal("0.5"));
        assertThat(jdbc.sql("SELECT cost FROM ai_usage ORDER BY attempt").query(BigDecimal.class).list())
                .allSatisfy(cost -> assertThat(cost).isEqualByComparingTo("2")).hasSize(2);
    }

    /** The oldest job, claimed by an instance that has this price for a million tokens of either kind. */
    private Job claimAfterRestart(BigDecimal price) {
        Model old = properties.ai().models().get(properties.ai().model());
        QuestEngineProperties changed = with(properties.ai().dailySpendLimit(), new Model(old.plansPerMonth(),
                old.jobInputTokens(), old.jobOutputTokens(), price, price, null,
                false, null));
        AiModels models = new AiModels(changed);
        JobStore restarted = new JobStore(jdbc, json, entities, models, usage, allowances, event -> { }, transactions,
                changed);
        return transaction.execute(status -> restarted.claim(Set.of(JobKind.GENERATE), UUID.randomUUID(),
                Duration.ofMinutes(1), 3)).orElseThrow();
    }

    /** The same service after a restart with other limits, on the same database. */
    private JobService with(BigDecimal dailyLimit, int plansPerMonth) {
        Model old = properties.ai().models().get(properties.ai().model());
        QuestEngineProperties changed = with(dailyLimit, new Model(plansPerMonth, old.jobInputTokens(),
                old.jobOutputTokens(), old.inputPrice(), old.outputPrice(), null, false,
                null));
        // The rest is for jobs that the user's own key pays for.
        return new JobService(store, allowances, new AiModels(changed), new SpendLimit(jdbc, changed), null, null, null,
                changed);
    }

    private QuestEngineProperties with(BigDecimal dailyLimit, Model model) {
        QuestEngineProperties old = properties;
        return new QuestEngineProperties(old.graph(), old.dailyBudget(), old.rateLimits(), old.requestSize(),
                old.catalog(), old.policy(), old.jobs(), old.planCache(),
                new Ai(old.ai().model(), dailyLimit, Map.of(old.ai().model(), model)), old.generation(),
                old.ownKeys(), old.safety(), old.preview());
    }

    /** This service is not a Spring bean, so its transaction is made here. */
    private JobService.Submission submit(JobService service, String key) {
        return transaction.execute(status -> service.submit(ann, JobKind.GENERATE, input("{}"), key));
    }

    private void fill() {
        for (String key : List.of("fill 1", "fill 2", "fill 3")) {
            submit(ann, key);
        }
    }

    private JobService.Submission submit(UUID user, String key) {
        return jobs.submit(user, JobKind.GENERATE, input("{}"), key);
    }

    private Job claim() {
        return store.claim(Set.of(JobKind.GENERATE), UUID.randomUUID(), Duration.ofMinutes(1), 3).orElseThrow();
    }

    private static void assertUnavailable(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, ex -> {
            assertThat(ex.status().value()).isEqualTo(503);
            assertThat(ex.error().code()).isEqualTo("GENERATION_UNAVAILABLE");
            assertThat(ex.error().details()).as("no figures for the client").isEmpty();
        });
    }
}
