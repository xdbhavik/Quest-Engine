package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Deadlines and dead workers. There is no handler, so the test is the only worker: one that claims a job and is never
 * heard from again is a killed worker.
 */
@SpringBootTest(properties = {"quest-engine.jobs.sweep=1h", "quest-engine.jobs.save-timeout=2s"})
@Import(PostgresContainer.class)
@DirtiesContext
class JobSweeperIT {

    private static final Set<JobKind> KINDS = Set.of(JobKind.GENERATE);

    @Autowired
    private JobService jobs;
    @Autowired
    private JobStore store;
    @Autowired
    private JobSweeper sweeper;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private TaskScheduler scheduler;
    @Autowired
    private TransactionTemplate transaction;
    private UUID ann;

    @BeforeEach
    void account() {
        clear();
        ann = Jobs.user(jdbc, "ann");
    }

    @AfterEach
    void clear() {
        // Freed rather than deleted: ShedLock remembers that the row exists and would not make it again.
        jdbc.sql("UPDATE shedlock SET lock_until = now() AT TIME ZONE 'UTC' WHERE name = 'job-sweeper'").update();
        Jobs.clear(jdbc);
    }

    @Test
    void anotherScheduledJobThatTakesLongDoesNotHoldUpTheSweeper() throws Exception {
        CountDownLatch busy = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        scheduler.schedule(() -> {
            busy.countDown();
            try {
                finish.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }, Instant.now());
        try {
            assertThat(busy.await(10, TimeUnit.SECONDS)).isTrue();
            UUID id = queue("one");
            claim(UUID.randomUUID());
            expireLease();

            scheduler.schedule(sweeper::sweep, Instant.now()).get(10, TimeUnit.SECONDS);

            assertThat(row(id)).containsEntry("status", "QUEUED");
        } finally {
            finish.countDown();
        }
    }

    @Test
    void aKilledWorkersJobIsTakenUpAgainAndFailsAfterTheThirdAttempt() {
        UUID id = queue("one");
        for (int attempt = 1; attempt <= 3; attempt++) {
            UUID dead = UUID.randomUUID();
            assertThat(claim(dead).attempts()).isEqualTo(attempt);
            expireLease();

            sweeper.sweep();

            assertThat(row(id)).containsEntry("status", attempt < 3 ? "QUEUED" : "FAILED")
                    .containsEntry("error_code", attempt < 3 ? null : "LEASE_EXPIRED")
                    .containsEntry("lease_owner", null);
            // The worker was only slow after all.
            assertThat(store.finish(id, dead, new JobOutcome.Succeeded(null), 3)).isFalse();
        }
    }

    @Test
    void aLiveLeaseAndAFinishedJobAreLeftAlone() {
        UUID id = queue("one");
        claim(UUID.randomUUID());
        Map<String, Object> before = row(id);

        sweeper.sweep();
        assertThat(row(id)).isEqualTo(before);

        jdbc.sql("UPDATE generation_jobs SET status = 'SUCCEEDED', lease_owner = NULL, lease_expires_at = NULL, "
                + "deadline_at = now() - interval '1 hour'").update();
        sweeper.sweep();
        assertThat(row(id)).containsEntry("status", "SUCCEEDED");
    }

    @Test
    void aQueuedOrRunningJobPastItsDeadlineTimesOut() {
        UUID running = queue("running");
        claim(UUID.randomUUID());
        UUID queued = queue("queued");
        jdbc.sql("UPDATE generation_jobs SET deadline_at = now() - interval '1 second'").update();

        sweeper.sweep();

        for (UUID id : List.of(running, queued)) {
            assertThat(row(id)).containsEntry("status", "FAILED").containsEntry("error_code", "TIMED_OUT")
                    .containsEntry("lease_owner", null);
        }
    }

    @Test
    void twoSweepersAtOnceMoveEachJobOnce() throws Exception {
        for (int i = 0; i < 40; i++) {
            queue("job " + i);
            claim(UUID.randomUUID());
        }
        expireLease();

        List<List<JobStore.Moved>> moved = together(() -> store.recover(3), () -> store.recover(3));

        assertThat(moved.get(0).size() + moved.get(1).size()).isEqualTo(40);
        assertThat(jdbc.sql("SELECT count(*) FROM generation_jobs WHERE status = 'QUEUED' AND attempts = 1")
                .query(Integer.class).single()).isEqualTo(40);
    }

    @Test
    void aFinishAgainstARecoveryHasOneWinner() throws Exception {
        for (int i = 0; i < 30; i++) {
            UUID id = queue("job " + i);
            UUID owner = UUID.randomUUID();
            claim(owner);
            expireLease();

            List<Boolean> won = together(() -> store.finish(id, owner, new JobOutcome.Succeeded(null), 3),
                    () -> !store.recover(3).isEmpty());

            assertThat(won).containsExactlyInAnyOrder(true, false);
            assertThat(row(id)).containsEntry("status", won.getFirst() ? "SUCCEEDED" : "QUEUED");
            jdbc.sql("DELETE FROM generation_jobs").update();
        }
    }

    @Test
    void aLockedJobHoldsUpTheSweepOfNoOther() {
        List<UUID> lost = List.of(queue("lost, locked"), queue("lost, free"));
        claim(UUID.randomUUID());
        claim(UUID.randomUUID());
        expireLease();
        List<UUID> late = List.of(queue("late, locked"), queue("late, free"));
        jdbc.sql("UPDATE generation_jobs SET deadline_at = now() - interval '1 second' WHERE id IN (:ids)")
                .param("ids", late).update();

        transaction.executeWithoutResult(status -> {
            jdbc.sql("SELECT id FROM generation_jobs WHERE id IN (:ids) FOR UPDATE")
                    .param("ids", List.of(lost.getFirst(), late.getFirst())).query(UUID.class).list();
            ExecutorService other = Executors.newSingleThreadExecutor();
            try {
                other.submit(sweeper::sweep).get(10, TimeUnit.SECONDS);
            } catch (Exception ex) {
                throw new AssertionError(ex);
            } finally {
                other.shutdown();
            }
        });

        assertThat(row(lost.getLast())).containsEntry("status", "QUEUED");
        assertThat(row(late.getLast())).containsEntry("status", "FAILED").containsEntry("error_code", "TIMED_OUT");
        assertThat(row(lost.getFirst())).containsEntry("status", "RUNNING");
        assertThat(row(late.getFirst())).containsEntry("status", "QUEUED");
        // The next sweep takes the ones that were locked.
        assertThat(store.timeOut()).extracting(JobStore.Moved::id).containsExactly(late.getFirst());
        assertThat(store.recover(3)).extracting(JobStore.Moved::id).containsExactly(lost.getFirst());
    }

    @Test
    void aSaveThatHangsLosesTheJobAndWritesNothingWhenItWakes() throws Exception {
        UUID id = queue("one");
        UUID owner = UUID.randomUUID();
        claim(owner);
        expireLease();
        CountDownLatch saving = new CountDownLatch(1);
        CountDownLatch wake = new CountDownLatch(1);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<Boolean> finish = worker.submit(() -> store.finish(id, owner, new JobOutcome.Succeeded(() -> {
                jdbc.sql("UPDATE users SET username = 'half-way'").update();
                saving.countDown();
                try {
                    wake.await(60, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                return null;
            }), 3));
            assertThat(saving.await(10, TimeUnit.SECONDS)).isTrue();

            Await.until("the job to be taken back", () -> !store.recover(3).isEmpty());
            wake.countDown();

            // Worth trying again, which then finds that the job is no longer this worker's.
            assertThatThrownBy(() -> finish.get(10, TimeUnit.SECONDS))
                    .satisfies(ex -> assertThat(DatabaseFailures.isTransient(ex)).isTrue());
            assertThat(store.finish(id, owner, new JobOutcome.Succeeded(null), 3)).isFalse();
            assertThat(row(id)).containsEntry("status", "QUEUED").containsEntry("attempts", 1);
            assertThat(jdbc.sql("SELECT username FROM users").query(String.class).single()).isEqualTo("ann");
        } finally {
            wake.countDown();
            worker.shutdownNow();
        }
    }

    @Test
    void theScheduleSweepsUnderItsLock() {
        queue("one");
        jdbc.sql("UPDATE generation_jobs SET deadline_at = now() - interval '1 second'").update();
        // Another instance holds the lock, so this one does nothing.
        jdbc.sql("INSERT INTO shedlock (name, lock_until, locked_at, locked_by) VALUES ('job-sweeper', "
                + "(now() AT TIME ZONE 'UTC') + interval '1 hour', now() AT TIME ZONE 'UTC', 'other') "
                + "ON CONFLICT (name) DO UPDATE SET lock_until = excluded.lock_until").update();

        sweeper.sweep();

        assertThat(jdbc.sql("SELECT status FROM generation_jobs").query(String.class).single()).isEqualTo("QUEUED");
    }

    private static <T> List<T> together(java.util.concurrent.Callable<T> first,
            java.util.concurrent.Callable<T> second) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<T> one = threads.submit(() -> {
                start.await();
                return first.call();
            });
            Future<T> two = threads.submit(() -> {
                start.await();
                return second.call();
            });
            return List.of(one.get(20, TimeUnit.SECONDS), two.get(20, TimeUnit.SECONDS));
        }
    }

    private UUID queue(String key) {
        return jobs.submit(ann, JobKind.GENERATE, input("{}"), key).job().id();
    }

    private Job claim(UUID owner) {
        return store.claim(KINDS, owner, Duration.ofMinutes(1), 3).orElseThrow();
    }

    private void expireLease() {
        jdbc.sql("UPDATE generation_jobs SET lease_expires_at = now() - interval '1 second' "
                + "WHERE status = 'RUNNING'").update();
    }

    private Map<String, Object> row(UUID id) {
        return jdbc.sql("SELECT * FROM generation_jobs WHERE id = ?").param(id).query().singleRow();
    }
}
