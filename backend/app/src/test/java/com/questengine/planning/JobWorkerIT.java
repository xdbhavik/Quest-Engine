package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.PostgresContainer;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** The running worker, with a short lease and a fake handler. */
@SpringBootTest(properties = {"quest-engine.jobs.poll=50ms", "quest-engine.jobs.lease=1s",
        "quest-engine.jobs.renew-every=200ms"})
@Import({PostgresContainer.class, FakeHandler.Beans.class})
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class JobWorkerIT {

    @Autowired
    private JobService jobs;
    @Autowired
    private FakeHandler handler;
    @Autowired
    private JdbcClient jdbc;
    private UUID ann;

    @BeforeEach
    void account() {
        handler.reset();
        Jobs.clear(jdbc);
        ann = Jobs.user(jdbc, "ann");
    }

    @AfterEach
    void clear() throws InterruptedException {
        Await.until("jobs to end", () -> count("status IN ('QUEUED', 'RUNNING')") == 0);
        Jobs.clear(jdbc);
    }

    @Test
    void aQueuedJobRunsOutsideAnyTransaction() throws Exception {
        handler.will(job -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(job.input().get("goal").asText()).isEqualTo("chess");
            return new JobOutcome.Succeeded(null);
        });

        UUID id = jobs.submit(ann, JobKind.GENERATE, input("{\"goal\":\"chess\"}"), "k").job().id();

        awaitStatus(id, "SUCCEEDED");
        assertThat(row(id)).containsEntry("attempts", 1).containsEntry("lease_owner", null);
    }

    @Test
    void aJobThatKeepsThrowingFailsAfterThreeAttempts() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        handler.will(job -> {
            runs.incrementAndGet();
            throw new IllegalStateException("broken");
        });

        UUID id = queue("k");

        awaitStatus(id, "FAILED");
        assertThat(runs).hasValue(3);
        assertThat(row(id)).containsEntry("attempts", 3).containsEntry("error_code", "INTERNAL_ERROR");
    }

    @Test
    void anErrorCountsAsAFailedAttemptAndItsMessageIsNotLogged(CapturedOutput output) throws Exception {
        AtomicInteger runs = new AtomicInteger();
        handler.will(job -> {
            if (runs.incrementAndGet() == 1) {
                throw new StackOverflowError("reading secret-9b2e");
            }
            return new JobOutcome.Succeeded(null);
        });

        UUID id = queue("k");

        awaitStatus(id, "SUCCEEDED");
        assertThat(row(id)).containsEntry("attempts", 2);
        // Recorded by the worker, not found by the sweeper after the lease ran out.
        assertThat(output.getAll()).contains("failed with java.lang.StackOverflowError at", "ended: Retry")
                .doesNotContain("secret-9b2e");
    }

    @Test
    void theLeaseIsRenewedWhileTheWorkGoesOn() throws Exception {
        CountDownLatch finish = new CountDownLatch(1);
        handler.will(job -> {
            finish.await(20, TimeUnit.SECONDS);
            return new JobOutcome.Succeeded(null);
        });
        UUID id = queue("k");
        awaitStatus(id, "RUNNING");

        // Far longer than the lease: without renewal it would run out.
        Thread.sleep(2500);

        assertThat(count("lease_expires_at > now()")).isOne();
        finish.countDown();
        awaitStatus(id, "SUCCEEDED");
        assertThat(row(id)).containsEntry("attempts", 1);
    }

    @Test
    void workThatLosesItsLeaseIsInterruptedAndRecordsNothing() throws Exception {
        CountDownLatch interrupted = new CountDownLatch(1);
        handler.will(job -> {
            try {
                Thread.sleep(20_000);
            } catch (InterruptedException ex) {
                interrupted.countDown();
            }
            return new JobOutcome.Failed("LATE", null);
        });
        UUID id = queue("k");
        awaitStatus(id, "RUNNING");

        // Someone else now holds it.
        jdbc.sql("UPDATE generation_jobs SET lease_owner = gen_random_uuid(), "
                + "lease_expires_at = now() + interval '1 hour'").update();

        assertThat(interrupted.await(10, TimeUnit.SECONDS)).isTrue();
        Thread.sleep(300);
        assertThat(row(id)).containsEntry("status", "RUNNING").containsEntry("error_code", null);
        jdbc.sql("UPDATE generation_jobs SET status = 'SUCCEEDED', lease_owner = NULL, lease_expires_at = NULL")
                .update();
    }

    @Test
    void noMoreJobsRunAtOnceThanThereAreWorkers() throws Exception {
        AtomicInteger now = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        handler.will(job -> {
            most.accumulateAndGet(now.incrementAndGet(), Math::max);
            Thread.sleep(200);
            now.decrementAndGet();
            return new JobOutcome.Succeeded(null);
        });

        for (int i = 0; i < 6; i++) {
            queue("k" + i);
        }

        Await.until("six successes", () -> count("status = 'SUCCEEDED'") == 6);
        assertThat(most).hasValue(2);
    }

    @Test
    void aKindWithoutAHandlerStaysQueued() throws Exception {
        UUID replan = jobs.submit(ann, JobKind.REPLAN, input("{}"), "replan").job().id();
        UUID generate = queue("generate");

        awaitStatus(generate, "SUCCEEDED");

        assertThat(row(replan)).containsEntry("status", "QUEUED").containsEntry("attempts", 0);
        jdbc.sql("DELETE FROM generation_jobs WHERE id = ?").param(replan).update();
    }

    @Test
    void aDatabaseFailureWhileFinishingIsRetriedWithTheLeaseKeptAndTheWorkNotRepeated() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        AtomicInteger saves = new AtomicInteger();
        AtomicLong until = new AtomicLong();
        handler.will(job -> {
            runs.incrementAndGet();
            // Longer than the lease, which only renewal can outlast.
            until.set(System.nanoTime() + 2_500_000_000L);
            return new JobOutcome.Succeeded(() -> {
                saves.incrementAndGet();
                if (System.nanoTime() < until.get()) {
                    throw new TransientDataAccessResourceException("not now");
                }
                return null;
            });
        });

        UUID id = queue("k");

        awaitStatus(id, "SUCCEEDED");
        assertThat(saves.get()).isGreaterThan(1);
        assertThat(runs).hasValue(1);
        assertThat(row(id)).containsEntry("attempts", 1);
    }

    @Test
    void aResultThatCanNeverBeSavedFailsTheJobWithoutRepeatingTheWork(CapturedOutput output) throws Exception {
        AtomicInteger runs = new AtomicInteger();
        handler.will(job -> {
            runs.incrementAndGet();
            return new JobOutcome.Succeeded(() -> {
                throw new IllegalStateException("cannot save secret-4c1d");
            });
        });

        UUID id = queue("k");

        awaitStatus(id, "FAILED");
        assertThat(runs).hasValue(1);
        assertThat(row(id)).containsEntry("attempts", 1).containsEntry("error_code", "RESULT_NOT_SAVED");
        assertThat(output.getAll()).contains("Could not record attempt").doesNotContain("secret-4c1d");
    }

    @Test
    void aSlowSaveDoesNotStopAnotherJobsLeaseBeingRenewed() throws Exception {
        CountDownLatch saving = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        handler.will(job -> {
            if (job.input().has("slow")) {
                return new JobOutcome.Succeeded(() -> {
                    saving.countDown();
                    awaitQuietly(finish);
                    return null;
                });
            }
            awaitQuietly(finish);
            return new JobOutcome.Succeeded(null);
        });
        UUID slow = jobs.submit(ann, JobKind.GENERATE, input("{\"slow\":true}"), "slow").job().id();
        UUID other = queue("other");
        assertThat(saving.await(10, TimeUnit.SECONDS)).isTrue();
        awaitStatus(other, "RUNNING");

        // Longer than the lease. The first job's renewal is waiting for its locked row all this time.
        Thread.sleep(2000);

        assertThat(count("lease_expires_at > now() AND id = '" + other + "'")).isOne();
        finish.countDown();
        awaitStatus(slow, "SUCCEEDED");
        awaitStatus(other, "SUCCEEDED");
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(20, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private UUID queue(String key) {
        return jobs.submit(ann, JobKind.GENERATE, input("{}"), key).job().id();
    }

    private void awaitStatus(UUID id, String status) throws InterruptedException {
        Await.until(status, () -> status.equals(row(id).get("status")));
    }

    private Map<String, Object> row(UUID id) {
        return jdbc.sql("SELECT * FROM generation_jobs WHERE id = ?").param(id).query().singleRow();
    }

    private int count(String where) {
        return jdbc.sql("SELECT count(*) FROM generation_jobs WHERE " + where).query(Integer.class).single();
    }
}
