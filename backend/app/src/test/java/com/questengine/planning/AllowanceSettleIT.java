package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.shared.error.ApiException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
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

/**
 * Success uses a job's unit up, every other end gives it back, and each happens once. No handler exists here, so the
 * test is the only worker. After each test the counters must be what the jobs say.
 */
@SpringBootTest(properties = {"quest-engine.jobs.sweep=1h",
        "quest-engine.ai.models.[anthropic/placeholder-model].plans-per-month=60"})
@Import(PostgresContainer.class)
@ExtendWith(OutputCaptureExtension.class)
class AllowanceSettleIT {

    private static final JobOutcome DONE = new JobOutcome.Succeeded(null);

    @Autowired
    private JobService jobs;
    @Autowired
    private JobStore store;
    @Autowired
    private JobSweeper sweeper;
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
        Jobs.assertCountersMatchJobs(jdbc);
        Jobs.clear(jdbc);
    }

    @Test
    void successUsesTheUnitOnce() {
        UUID id = queue("one");
        UUID owner = claim();

        assertThat(store.finish(id, owner, DONE, 3)).isTrue();
        assertThat(store.finish(id, owner, DONE, 3)).isFalse();

        assertCounters(0, 1);
    }

    @Test
    void aFailureGivesTheUnitBackOnce() {
        UUID id = queue("one");
        UUID owner = claim();

        assertThat(store.finish(id, owner, new JobOutcome.Failed("REFUSED", null), 3)).isTrue();
        assertThat(store.finish(id, owner, new JobOutcome.Failed("REFUSED", null), 3)).isFalse();
        assertThat(store.release(id, owner, 3)).isEmpty();

        assertCounters(0, 0);
    }

    @Test
    void retriesKeepTheUnitUntilTheLastOneFails() {
        UUID id = queue("one");
        for (int attempt = 1; attempt <= 3; attempt++) {
            store.finish(id, claim(), new JobOutcome.Retry("BAD_OUTPUT", null), 3);
            assertCounters(attempt < 3 ? 1 : 0, 0);
        }
    }

    @Test
    void aTimeoutGivesTheUnitBackWhetherQueuedOrRunning() {
        queue("running");
        UUID owner = claim();
        UUID running = jdbc.sql("SELECT id FROM generation_jobs").query(UUID.class).single();
        queue("queued");
        expireDeadlines();

        assertThat(store.timeOut()).hasSize(2);
        assertThat(store.timeOut()).isEmpty();
        assertThat(store.finish(running, owner, DONE, 3)).isFalse();

        assertCounters(0, 0);
    }

    @Test
    void aDeadWorkersJobKeepsTheUnitUntilItsLastAttempt() {
        queue("one");
        for (int attempt = 1; attempt <= 3; attempt++) {
            claim();
            expireLeases();
            assertThat(store.recover(3)).hasSize(1);
            assertCounters(attempt < 3 ? 1 : 0, 0);
        }
    }

    @Test
    void aShutdownKeepsTheUnitUnlessItWasTheLastAttempt() {
        UUID id = queue("one");
        for (int attempt = 1; attempt <= 3; attempt++) {
            store.unclaim(id, claim());
            assertCounters(1, 0);
            store.release(id, claim(), 3);
            assertCounters(attempt < 3 ? 1 : 0, 0);
        }
    }

    @Test
    void aSaveThatFailsSettlesNothing() {
        UUID id = queue("one");
        UUID owner = claim();

        assertThatThrownBy(() -> store.finish(id, owner, new JobOutcome.Succeeded(() -> {
            throw new IllegalStateException("half way");
        }), 3)).hasMessageContaining("half way");
        assertCounters(1, 0);

        // A version that does not exist, so the status cannot be set.
        assertThatThrownBy(() -> store.finish(id, owner, new JobOutcome.Succeeded(UUID::randomUUID), 3))
                .isInstanceOf(RuntimeException.class);
        assertCounters(1, 0);
    }

    @Test
    void aUnitGivenBackCanBeUsedAgainAndOneUsedCannot() {
        for (int i = 0; i < 59; i++) {
            store.finish(queue("done " + i), claim(), DONE, 3);
        }
        UUID last = queue("last");
        assertThatThrownBy(() -> queue("too many")).isInstanceOf(ApiException.class);

        store.finish(last, claim(), new JobOutcome.Failed("REFUSED", null), 3);

        UUID again = queue("too many");
        store.finish(again, claim(), DONE, 3);
        assertThatThrownBy(() -> queue("more")).isInstanceOf(ApiException.class);
        assertCounters(0, 60);
    }

    @Test
    void aJobThatEndsInTheNextMonthIsSettledInTheMonthItWasReservedIn() {
        UUID done = queue("done");
        UUID owner = claim();
        UUID failed = queue("failed");
        UUID other = claim();
        jdbc.sql("UPDATE ai_allowances SET period_start = period_start - interval '1 month'").update();
        queue("this month");

        store.finish(done, owner, DONE, 3);
        store.finish(failed, other, new JobOutcome.Failed("REFUSED", null), 3);

        assertThat(jdbc.sql("SELECT reserved, used FROM ai_allowances ORDER BY period_start").query().listOfRows())
                .containsExactly(Map.of("reserved", 0, "used", 1), Map.of("reserved", 1, "used", 0));
    }

    @Test
    void oneSweepSettlesManyJobsOfManyUsers() {
        UUID bob = Jobs.user(jdbc, "bob");
        for (int i = 0; i < 5; i++) {
            queue("ann " + i);
            jobs.submit(bob, JobKind.GENERATE, input("{}"), "bob " + i);
        }
        store.finish(jdbc.sql("SELECT id FROM generation_jobs ORDER BY created_at, id LIMIT 1").query(UUID.class)
                .single(), claim(), DONE, 3);
        expireDeadlines();

        assertThat(store.timeOut()).hasSize(9);

        assertThat(jdbc.sql("SELECT sum(reserved) AS reserved, sum(used) AS used FROM ai_allowances").query()
                .singleRow()).containsEntry("reserved", 0L).containsEntry("used", 1L);
    }

    @Test
    void aFinishAgainstTheSweeperSettlesOnce() throws Exception {
        for (int i = 0; i < 20; i++) {
            UUID id = queue("lease " + i);
            jdbc.sql("UPDATE generation_jobs SET attempts = 2 WHERE id = ?").param(id).update();
            UUID owner = claim();
            expireLeases();

            List<Boolean> won = together(() -> store.finish(id, owner, DONE, 3), () -> !store.recover(3).isEmpty());

            assertThat(won).containsExactlyInAnyOrder(true, false);
            Jobs.assertCountersMatchJobs(jdbc);
        }
    }

    /** The two sweeps meet the users' jobs in opposite orders, so holding two allowances at once would deadlock. */
    @Test
    void twoSweepsOverTheSameUsersInOppositeOrdersNeitherDeadlockNorSettleTwice(CapturedOutput output)
            throws Exception {
        UUID bob = Jobs.user(jdbc, "bob");
        for (int round = 0; round < 5; round++) {
            List<UUID> lost = queueTen(bob, ann, "lost " + round);
            jdbc.sql("UPDATE generation_jobs SET status = 'RUNNING', attempts = 3, lease_owner = gen_random_uuid(), "
                    + "lease_expires_at = now() WHERE id IN (:ids)").param("ids", lost).update();
            List<UUID> late = queueTen(ann, bob, "late " + round);
            jdbc.sql("UPDATE generation_jobs SET deadline_at = now() WHERE id IN (:ids)").param("ids", late).update();

            List<List<JobStore.Moved>> moved = together(() -> store.recover(3), () -> store.timeOut());

            assertThat(moved.get(0)).extracting(JobStore.Moved::id).containsExactlyElementsOf(lost);
            assertThat(moved.get(1)).extracting(JobStore.Moved::id).containsExactlyElementsOf(late);
            Jobs.assertCountersMatchJobs(jdbc);
        }
        assertThat(output.getAll()).doesNotContain("Could not sweep");
    }

    /** Five jobs of one user and then five of the other, in the order a sweep takes them. */
    private List<UUID> queueTen(UUID first, UUID second, String key) {
        List<UUID> made = new java.util.ArrayList<>();
        for (int i = 0; i < 10; i++) {
            made.add(jobs.submit(i < 5 ? first : second, JobKind.GENERATE, input("{}"), key + " " + i).job().id());
        }
        return made;
    }

    @Test
    void aWrongCounterHoldsUpOnlyItsOwnJobsUntilItIsRepaired(CapturedOutput output) {
        UUID bob = Jobs.user(jdbc, "bob");
        for (String step : List.of("late", "lost")) {
            UUID broken = queue(step);
            UUID fine = jobs.submit(bob, JobKind.GENERATE, input("{}"), step).job().id();
            jdbc.sql("UPDATE generation_jobs SET " + (step.equals("late") ? "deadline_at = now()"
                    : "status = 'RUNNING', attempts = 3, lease_owner = gen_random_uuid(), lease_expires_at = now()")
                    + " WHERE id IN (:ids)").param("ids", List.of(broken, fine)).update();
            // Giving the unit back would now make it less than zero.
            jdbc.sql("UPDATE ai_allowances SET reserved = 0 WHERE user_id = ?").param(ann).update();
            Map<String, Object> before = row(broken);

            sweeper.sweep();
            assertThat(row(fine)).containsEntry("status", "FAILED");
            assertThat(row(broken)).isEqualTo(before);
            assertThat(reserved(bob)).isZero();

            jdbc.sql("UPDATE ai_allowances SET reserved = 1 WHERE user_id = ?").param(ann).update();
            store.timeOut();
            store.recover(3);
            assertThat(row(broken)).containsEntry("status", "FAILED");
            assertThat(reserved(ann)).isZero();
            assertThat(output.getAll()).contains("Could not sweep job " + broken);
        }
        assertThat(output.getAll()).doesNotContain("Failing row", ann.toString());
    }

    private Map<String, Object> row(UUID id) {
        return jdbc.sql("SELECT * FROM generation_jobs WHERE id = ?").param(id).query().singleRow();
    }

    private int reserved(UUID user) {
        return jdbc.sql("SELECT reserved FROM ai_allowances WHERE user_id = ?").param(user).query(Integer.class)
                .single();
    }

    @SafeVarargs
    private static <T> List<T> together(Callable<? extends T>... calls) throws Exception {
        CyclicBarrier start = new CyclicBarrier(calls.length);
        try (ExecutorService threads = Executors.newFixedThreadPool(calls.length)) {
            List<Future<T>> running = java.util.stream.Stream.of(calls).map(call -> threads.submit((Callable<T>) () -> {
                start.await();
                return call.call();
            })).toList();
            List<T> results = new java.util.ArrayList<>();
            for (Future<T> one : running) {
                results.add(one.get(20, TimeUnit.SECONDS));
            }
            return results;
        }
    }

    private UUID queue(String key) {
        return jobs.submit(ann, JobKind.GENERATE, input("{}"), key).job().id();
    }

    /** Claims the oldest queued job and returns the owner of its lease. */
    private UUID claim() {
        UUID owner = UUID.randomUUID();
        assertThat(store.claim(Set.of(JobKind.GENERATE), owner, Duration.ofMinutes(1), 3)).isPresent();
        return owner;
    }

    private void expireLeases() {
        jdbc.sql("UPDATE generation_jobs SET lease_expires_at = now() - interval '1 second' "
                + "WHERE status = 'RUNNING'").update();
    }

    private void expireDeadlines() {
        jdbc.sql("UPDATE generation_jobs SET deadline_at = now() - interval '1 second'").update();
    }

    private void assertCounters(int reserved, int used) {
        assertThat(jdbc.sql("SELECT reserved, used FROM ai_allowances").query().singleRow())
                .containsEntry("reserved", reserved).containsEntry("used", used);
    }
}
