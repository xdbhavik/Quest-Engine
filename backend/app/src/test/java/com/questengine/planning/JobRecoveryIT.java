package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.PostgresContainer;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;

/** The running worker and sweeper: recovery from a dead worker, and what stopping an instance does to its jobs. */
@SpringBootTest(properties = {"quest-engine.jobs.poll=50ms", "quest-engine.jobs.sweep=100ms",
        "quest-engine.jobs.shutdown-wait=1s", "quest-engine.jobs.save-timeout=2s"})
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
    @Autowired
    private TransactionTemplate transaction;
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
        Jobs.assertCountersMatchJobs(jdbc);
        Jobs.clear(jdbc);
    }

    @Test
    void theJobOfAWorkerThatDiedIsSweptBackAndRunByAnother() throws Exception {
        worker.stop();
        UUID id = queue();
        assertThat(store.claim(Set.of(JobKind.GENERATE), UUID.randomUUID(), Duration.ofMillis(200), 3))
                .isPresent();

        worker.start();

        awaitStatus(id, "SUCCEEDED");
        assertThat(row(id)).containsEntry("attempts", 2);
    }

    @Test
    void aWorkerStartedTwiceStillStopsClaiming() throws Exception {
        worker.stop();
        // Those of other test classes' workers.
        Set<Thread> others = pollers();
        worker.start();
        worker.start();

        worker.stop();

        Await.until("the pollers to end", () -> others.containsAll(pollers()));
    }

    private static Set<Thread> pollers() {
        return Thread.getAllStackTraces().keySet().stream().filter(thread -> thread.getName().equals("job-poll"))
                .collect(Collectors.toSet());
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

    @Test
    void aSaveThatHangsDoesNotKeepTheJobFromBeingQueuedAgainOnShutdown() throws Exception {
        CountDownLatch saving = new CountDownLatch(1);
        handler.will(job -> new JobOutcome.Succeeded(() -> {
            saving.countDown();
            try {
                Thread.sleep(15_000);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return null;
        }));
        UUID id = queue();
        assertThat(saving.await(10, TimeUnit.SECONDS)).isTrue();

        worker.stop();

        assertThat(row(id)).containsEntry("status", "QUEUED").containsEntry("attempts", 1)
                .containsEntry("lease_owner", null);
    }

    @Test
    void aSaveStatementThatHangsIsCutOffAndSavedAgainWithoutRepeatingTheWork() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        AtomicInteger saves = new AtomicInteger();
        handler.will(job -> {
            runs.incrementAndGet();
            return new JobOutcome.Succeeded(() -> {
                if (saves.incrementAndGet() == 1) {
                    jdbc.sql("SELECT 1 FROM pg_sleep(15)").query(Integer.class).single();
                }
                return null;
            });
        });

        UUID id = queue();

        awaitStatus(id, "SUCCEEDED");
        assertThat(saves).hasValue(2);
        assertThat(runs).hasValue(1);
        assertThat(row(id)).containsEntry("attempts", 1);
    }

    @Test
    void aJobClaimedJustAsShutdownBeginsIsPutBackAndKeepsItsAttempt() throws Exception {
        AtomicInteger runs = new AtomicInteger();

        UUID id = claimWhileStopping(runs, 0, false);

        assertThat(runs).hasValue(0);
        assertThat(row(id)).containsEntry("status", "QUEUED").containsEntry("attempts", 0)
                .containsEntry("lease_owner", null);
        worker.start();
        awaitStatus(id, "SUCCEEDED");
        assertThat(row(id)).containsEntry("attempts", 1);
    }

    @Test
    void aClaimThatArrivesAfterTheWorkerHasStoppedIsPutBackToo() throws Exception {
        AtomicInteger runs = new AtomicInteger();

        // Its third attempt, which would fail the job if it counted.
        UUID id = claimWhileStopping(runs, 2, true);

        assertThat(runs).hasValue(0);
        assertThat(row(id)).containsEntry("status", "QUEUED").containsEntry("attempts", 2)
                .containsEntry("lease_owner", null).containsEntry("error_code", null);
    }

    /** Stops the worker while its claim waits for a locked table, then lets the claim through. */
    private UUID claimWhileStopping(AtomicInteger runs, int attempts, boolean stopFirst) throws Exception {
        worker.stop();
        UUID id = queue();
        jdbc.sql("UPDATE generation_jobs SET attempts = ?").param(attempts).update();
        Object before = row(id).get("updated_at");
        handler.will(job -> {
            runs.incrementAndGet();
            return new JobOutcome.Succeeded(null);
        });
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch unlock = new CountDownLatch(1);
        ExecutorService others = Executors.newFixedThreadPool(2);
        try {
            Future<?> lock = others.submit(() -> transaction.executeWithoutResult(status -> {
                jdbc.sql("LOCK TABLE generation_jobs IN EXCLUSIVE MODE").update();
                locked.countDown();
                try {
                    unlock.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            worker.start();
            Await.until("the claim to wait", () -> jdbc.sql("SELECT count(*) FROM pg_stat_activity "
                    + "WHERE wait_event_type = 'Lock' AND query LIKE '%attempts = attempts + 1%'")
                    .query(Integer.class).single() == 1);
            Future<?> stop = others.submit(() -> worker.stop());
            Await.until("the stop to begin", () -> !worker.isRunning());
            if (stopFirst) {
                stop.get(10, TimeUnit.SECONDS);
            }
            unlock.countDown();
            lock.get(10, TimeUnit.SECONDS);
            stop.get(10, TimeUnit.SECONDS);
        } finally {
            unlock.countDown();
            others.shutdownNow();
        }
        // Claimed, which changes the time, and queued again. One read, as the claim may commit between two.
        Await.until("the job to be put back", () -> {
            Map<String, Object> now = row(id);
            return "QUEUED".equals(now.get("status")) && !before.equals(now.get("updated_at"));
        });
        return id;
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
