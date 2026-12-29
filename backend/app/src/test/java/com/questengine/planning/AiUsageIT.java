package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.PostgresContainer;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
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

/** One usage row for each attempt, however it ends. No handler exists here, so the test is the only worker. */
@SpringBootTest(properties = {"quest-engine.jobs.sweep=1h",
        // A draft may use 1000 and 2000 tokens, and its two checks 46,000 and 1,000 together. An attempt therefore costs at
        // most 47,000 x 3 + 3,000 x 15 millionths.
        "quest-engine.ai.models.[anthropic/placeholder-model].job-input-tokens=3000",
        "quest-engine.ai.models.[anthropic/placeholder-model].job-output-tokens=6000",
        "quest-engine.ai.models.[anthropic/placeholder-model].input-price=3",
        "quest-engine.ai.models.[anthropic/placeholder-model].output-price=15"})
@Import(PostgresContainer.class)
@ExtendWith(OutputCaptureExtension.class)
class AiUsageIT {

    private static final String MOST = "0.186";
    private static final JobOutcome DONE = new JobOutcome.Succeeded(null);

    @Autowired
    private JobService jobs;
    @Autowired
    private JobStore store;
    @Autowired
    private AiUsage usage;
    @Autowired
    private JdbcClient jdbc;
    private UUID ann;

    @BeforeEach
    void account() {
        Jobs.clear(jdbc);
        ann = Jobs.user(jdbc, "ann");
    }

    @AfterEach
    void clear() {
        Jobs.clear(jdbc);
    }

    @Test
    void aClaimedAttemptHasARowAtTheMostItMayCost() {
        UUID id = queue();
        assertThat(rows()).isEmpty();

        claim();

        assertThat(rows()).singleElement().satisfies(row -> assertThat(row).containsEntry("user_id", ann)
                .containsEntry("job_id", id).containsEntry("model", "anthropic/placeholder-model")
                .containsEntry("attempt", 1)
                .containsEntry("tokens_in", null).containsEntry("tokens_out", null).containsEntry("ended_at", null));
        assertRow(1, "RUNNING", MOST, true);
    }

    @Test
    void reportedTokensReplaceTheEstimateAndTheOutcomeFollows() {
        queue();
        Job job = claim();

        usage.report(job, 100, 200);
        assertRow(1, "RUNNING", "0.0033", false);
        store.finish(job.id(), job.leaseOwner(), DONE, 3);

        assertRow(1, "SUCCEEDED", "0.0033", false);
        assertThat(rows().getFirst()).containsEntry("tokens_in", 100).containsEntry("tokens_out", 200)
                .doesNotContainEntry("ended_at", null);
    }

    @Test
    void anAttemptThatReportsNothingStaysEstimatedAndOneWithoutACallCostsNothing() {
        queue();
        Job silent = claim();
        store.finish(silent.id(), silent.leaseOwner(), new JobOutcome.Retry("X", null), 3);
        Job noCall = claim();
        usage.report(noCall, 0, 0);
        store.finish(noCall.id(), noCall.leaseOwner(), new JobOutcome.Failed("REFUSED", null), 3);

        assertRow(1, "FAILED", MOST, true);
        assertRow(2, "FAILED", "0", false);
    }

    @Test
    void everyRetryHasItsOwnRow() {
        queue();
        for (int attempt = 1; attempt <= 3; attempt++) {
            Job job = claim();
            usage.report(job, attempt, 0);
            store.finish(job.id(), job.leaseOwner(), attempt < 3 ? new JobOutcome.Retry("X", null) : DONE, 3);
        }

        assertThat(rows()).extracting(row -> row.get("attempt") + " " + row.get("outcome") + " "
                + row.get("tokens_in")).containsExactly("1 FAILED 1", "2 FAILED 2", "3 SUCCEEDED 3");
    }

    @Test
    void aKilledWorkerATimeoutAndAShutdownLeaveTheirRows() {
        UUID id = queue();
        claim();
        jdbc.sql("UPDATE generation_jobs SET lease_expires_at = now() - interval '1 second'").update();
        store.recover(3);
        store.release(id, claim().leaseOwner(), 3);
        claim();
        jdbc.sql("UPDATE generation_jobs SET deadline_at = now() - interval '1 second'").update();
        store.timeOut();

        assertRow(1, "LEASE_EXPIRED", MOST, true);
        assertRow(2, "INTERRUPTED", MOST, true);
        assertRow(3, "TIMED_OUT", MOST, true);
    }

    @Test
    void anAttemptThatNeverBeganLeavesNoRowAndItsNumberIsUsedAgain() {
        UUID id = queue();
        store.release(id, claim().leaseOwner(), 3);

        store.unclaim(id, claim().leaseOwner());
        assertThat(rows()).hasSize(1);

        claim();
        assertRow(1, "INTERRUPTED", MOST, true);
        assertRow(2, "RUNNING", MOST, true);
    }

    @Test
    void aSaveThatFailsLeavesTheRowOpenWithItsTokens() {
        queue();
        Job job = claim();
        usage.report(job, 100, 200);

        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> store.finish(job.id(), job.leaseOwner(),
                new JobOutcome.Succeeded(() -> {
                    throw new IllegalStateException("half way");
                }), 3))).isNotNull();

        assertRow(1, "RUNNING", "0.0033", false);
    }

    @Test
    void aLateReportCountsForItsOwnAttempt() {
        queue();
        Job lost = claim();
        jdbc.sql("UPDATE generation_jobs SET lease_expires_at = now() - interval '1 second'").update();
        store.recover(3);
        claim();

        usage.report(lost, 100, 200);

        assertRow(1, "LEASE_EXPIRED", "0.0033", false);
        assertRow(2, "RUNNING", MOST, true);
    }

    @Test
    void onlyTheFirstReportOfAnAttemptCounts() throws Exception {
        queue();
        Job job = claim();
        usage.report(job, 100, 200);
        usage.report(job, 1, 1);
        assertRow(1, "RUNNING", "0.0033", false);

        Jobs.clearJobs(jdbc);
        queue("again");
        Job other = claim();
        try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
            List<Future<?>> reports = IntStream.rangeClosed(1, 8).<Future<?>>mapToObj(
                    i -> threads.submit(() -> usage.report(other, i, i))).toList();
            for (Future<?> report : reports) {
                report.get(20, TimeUnit.SECONDS);
            }
        }
        // One of them, whole.
        Map<String, Object> row = rows().getFirst();
        assertThat(row.get("tokens_in")).isEqualTo(row.get("tokens_out"));
        assertThat((BigDecimal) row.get("cost")).isEqualByComparingTo(
                new BigDecimal("0.000018").multiply(BigDecimal.valueOf((Integer) row.get("tokens_in"))));
    }

    @Test
    void moreTokensThanAllowedAreRecordedAsTheyAre() {
        queue();
        Job job = claim();

        usage.report(job, 0, 1_000_000);

        assertRow(1, "RUNNING", "15", false);
    }

    @Test
    void aReportThatCannotBeRecordedKeepsTheEstimateAndNeverThrows(CapturedOutput output) {
        queue();
        Job job = claim();
        usage.report(job, -1, 5);
        assertRow(1, "RUNNING", MOST, true);

        jdbc.sql("ALTER TABLE ai_usage ADD CONSTRAINT test_refuses CHECK (tokens_in IS NULL)").update();
        try {
            usage.report(job, 100, 200);
        } finally {
            jdbc.sql("ALTER TABLE ai_usage DROP CONSTRAINT test_refuses").update();
        }

        assertRow(1, "RUNNING", MOST, true);
        assertThat(output.getAll()).contains("fewer than zero tokens", "Could not record the tokens");
    }

    @Test
    void aModelWithoutAPriceKeepsTheEstimateBesideItsTokens() {
        queue();
        jdbc.sql("UPDATE generation_jobs SET model = 'retired-model'").update();
        Job job = claim();

        usage.report(job, 100, 200);

        assertRow(1, "RUNNING", MOST, true);
        assertThat(rows().getFirst()).containsEntry("model", "retired-model").containsEntry("tokens_in", 100);
    }

    private UUID queue() {
        return queue("one");
    }

    private UUID queue(String key) {
        return jobs.submit(ann, JobKind.GENERATE, input("{}"), key).job().id();
    }

    private Job claim() {
        return store.claim(Set.of(JobKind.GENERATE), UUID.randomUUID(), Duration.ofMinutes(1), 3).orElseThrow();
    }

    private List<Map<String, Object>> rows() {
        return jdbc.sql("SELECT * FROM ai_usage ORDER BY attempt").query().listOfRows();
    }

    private void assertRow(int attempt, String outcome, String cost, boolean estimated) {
        Map<String, Object> row = rows().get(attempt - 1);
        assertThat(row).containsEntry("attempt", attempt).containsEntry("outcome", outcome)
                .containsEntry("estimated", estimated);
        assertThat((BigDecimal) row.get("cost")).isEqualByComparingTo(cost);
    }
}
