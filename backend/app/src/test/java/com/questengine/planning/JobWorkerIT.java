package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.PostgresContainer;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** The running worker, with a short lease and a fake handler. */
@SpringBootTest(properties = {"quest-engine.jobs.poll=50ms", "quest-engine.jobs.lease=1s",
        "quest-engine.jobs.renew-every=200ms"})
@Import({PostgresContainer.class, FakeHandler.Beans.class})
@DirtiesContext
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
