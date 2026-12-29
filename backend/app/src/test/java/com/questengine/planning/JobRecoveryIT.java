package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.PostgresContainer;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;

/** The running worker and sweeper: recovery from a dead worker, and what stopping an instance does to its jobs. */
@SpringBootTest(properties = {"quest-engine.jobs.poll=50ms", "quest-engine.jobs.sweep=100ms",
        "quest-engine.jobs.shutdown-wait=1s"})
@Import({PostgresContainer.class, FakeHandler.Beans.class})
@DirtiesContext
class JobRecoveryIT {

    @Autowired
    private JobService jobs;
    @Autowired
    private JobStore store;
    @Autowired
    private JobWorker worker;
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
        worker.start();
    }

    @AfterEach
    void clear() throws InterruptedException {
        worker.stop();
        Jobs.clear(jdbc);
    }

    @Test
    void theJobOfAWorkerThatDiedIsSweptBackAndRunByAnother() throws Exception {
        worker.stop();
        UUID id = queue();
        assertThat(store.claim(Set.of(JobKind.GENERATE), UUID.randomUUID(), java.time.Duration.ofMillis(200), 3))
                .isPresent();

        worker.start();

        awaitStatus(id, "SUCCEEDED");
        assertThat(row(id)).containsEntry("attempts", 2);
    }

    @Test
    void aJobThatEndsWithinTheWaitIsRecordedOnShutdown() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        handler.will(job -> {
            started.countDown();
            Thread.sleep(300);
            return new JobOutcome.Succeeded(null);
        });
        UUID id = queue();
        assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();

        worker.stop();

        assertThat(row(id)).containsEntry("status", "SUCCEEDED");
    }

    @Test
    void aLongerJobIsInterruptedAndQueuedAgainAndNothingNewIsClaimed() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        handler.will(job -> {
            started.countDown();
            Thread.sleep(30_000);
            return new JobOutcome.Succeeded(null);
        });
        UUID id = queue();
        assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();

        worker.stop();

        assertThat(row(id)).containsEntry("status", "QUEUED").containsEntry("attempts", 1)
                .containsEntry("lease_owner", null).containsEntry("error_code", null);
        Thread.sleep(300);
        assertThat(row(id)).containsEntry("status", "QUEUED");
    }

    @Test
    void workThatIgnoresTheInterruptIsQueuedAgainAndItsLateResultRefused() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        CountDownLatch returned = new CountDownLatch(1);
        handler.will(job -> {
            started.countDown();
            while (true) {
                try {
                    finish.await();
                    break;
                } catch (InterruptedException ignored) {
                    // Carries on regardless.
                }
            }
            returned.countDown();
            return new JobOutcome.Succeeded(null);
        });
        UUID id = queue();
        assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();

        worker.stop();
        assertThat(row(id)).containsEntry("status", "QUEUED");

        finish.countDown();
        assertThat(returned.await(10, TimeUnit.SECONDS)).isTrue();
        Thread.sleep(300);
        assertThat(row(id)).containsEntry("status", "QUEUED");
    }

    @Test
    void aThirdAttemptCutOffByShutdownFailsTheJob() throws Exception {
        worker.stop();
        UUID id = queue();
        jdbc.sql("UPDATE generation_jobs SET attempts = 2").update();
        CountDownLatch started = new CountDownLatch(1);
        handler.will(job -> {
            started.countDown();
            Thread.sleep(30_000);
            return new JobOutcome.Succeeded(null);
        });
        worker.start();
        assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();

        worker.stop();

        assertThat(row(id)).containsEntry("status", "FAILED").containsEntry("error_code", "INTERRUPTED")
                .containsEntry("attempts", 3);
    }

    @Test
    void aResultThatCannotBeSavedBeforeShutdownIsGivenUpAndTheJobQueuedAgain() throws Exception {
        CountDownLatch saving = new CountDownLatch(1);
        handler.will(job -> new JobOutcome.Succeeded(() -> {
            saving.countDown();
            throw new TransientDataAccessResourceException("not now");
        }));
        UUID id = queue();
        assertThat(saving.await(10, TimeUnit.SECONDS)).isTrue();

        worker.stop();

        assertThat(row(id)).containsEntry("status", "QUEUED").containsEntry("attempts", 1)
                .containsEntry("lease_owner", null);
    }

    private UUID queue() {
        return jobs.submit(ann, JobKind.GENERATE, input("{}"), "k").job().id();
    }

    private void awaitStatus(UUID id, String status) throws InterruptedException {
        Await.until(status, () -> status.equals(row(id).get("status")));
    }

    private Map<String, Object> row(UUID id) {
        return jdbc.sql("SELECT * FROM generation_jobs WHERE id = ?").param(id).query().singleRow();
    }
}
