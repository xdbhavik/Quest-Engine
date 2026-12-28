package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.PostgresContainer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** Claiming, renewing and finishing a job. No handler exists here, so no worker takes the jobs away. */
@SpringBootTest(properties = "quest-engine.jobs.sweep=1h")
@Import(PostgresContainer.class)
class JobClaimIT {

    private static final Set<JobKind> KINDS = Set.of(JobKind.GENERATE);
    private static final Duration LEASE = Duration.ofSeconds(30);

    @Autowired
    private JobService jobs;
    @Autowired
    private JobStore store;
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
        Jobs.clear(jdbc);
    }

    @Test
    void theOldestJobOfAHandledKindIsClaimedAndItsAttemptCounted() {
        jobs.submit(ann, JobKind.REPLAN, input("{}"), "other kind");
        UUID older = queue("older");
        queue("newer");
        UUID owner = UUID.randomUUID();

        Job claimed = claim(owner).orElseThrow();

        assertThat(claimed.id()).isEqualTo(older);
        assertThat(claimed.status()).isEqualTo(JobStatus.RUNNING);
        assertThat(claimed.attempts()).isOne();
        assertThat(claimed.leaseOwner()).isEqualTo(owner);
    }

    @Test
    void aJobPastItsDeadlineIsNotClaimed() {
        UUID id = queue("late");
        expireDeadline(id);

        assertThat(claim(UUID.randomUUID())).isEmpty();
    }

    @Test
    void aClaimSkipsAJobSomeoneElseHoldsLocked() {
        UUID first = queue("first");
        UUID second = queue("second");

        transaction.executeWithoutResult(status -> {
            jdbc.sql("SELECT id FROM generation_jobs WHERE id = ? FOR UPDATE").param(first).query().singleRow();
            try (ExecutorService other = Executors.newSingleThreadExecutor()) {
                Job claimed = other.submit(() -> claim(UUID.randomUUID()).orElseThrow()).get(10, TimeUnit.SECONDS);
                assertThat(claimed.id()).isEqualTo(second);
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    void manyClaimersNeverTakeTheSameJob() throws Exception {
        for (int i = 0; i < 10; i++) {
            queue("job " + i);
        }
        ExecutorService threads = Executors.newFixedThreadPool(20);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<List<UUID>>> claimers = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                claimers.add(threads.submit(() -> {
                    start.await();
                    List<UUID> mine = new ArrayList<>();
                    for (Optional<Job> job = claim(UUID.randomUUID()); job.isPresent();
                            job = claim(UUID.randomUUID())) {
                        mine.add(job.get().id());
                    }
                    return mine;
                }));
            }
            start.countDown();
            List<UUID> claimed = new ArrayList<>();
            for (Future<List<UUID>> claimer : claimers) {
                claimed.addAll(claimer.get(30, TimeUnit.SECONDS));
            }

            assertThat(claimed).hasSize(10).doesNotHaveDuplicates();
        } finally {
            threads.shutdownNow();
        }
    }

    @Test
    void onlyTheOwnerRenewsAndFinishes() {
        UUID id = queue("one");
        UUID owner = UUID.randomUUID();
        claim(owner);
        Map<String, Object> claimed = row(id);
        UUID stranger = UUID.randomUUID();

        assertThat(store.renew(id, stranger, LEASE)).isFalse();
        assertThat(store.finish(id, stranger, new JobOutcome.Succeeded(null), 3)).isFalse();
        assertThat(row(id)).isEqualTo(claimed);

        assertThat(store.renew(id, owner, Duration.ofMinutes(1))).isTrue();
        assertThat(row(id).get("lease_expires_at")).isNotEqualTo(claimed.get("lease_expires_at"));
        assertThat(store.finish(id, owner, new JobOutcome.Succeeded(null), 3)).isTrue();
        assertThat(row(id)).containsEntry("status", "SUCCEEDED").containsEntry("lease_owner", null)
                .containsEntry("error_code", null);
        // A second finish, as a late repeat would be.
        assertThat(store.finish(id, owner, new JobOutcome.Failed("LATE", null), 3)).isFalse();
    }

    @Test
    void aWorkerThatLostTheJobToAnotherWritesNothing() {
        UUID id = queue("one");
        UUID old = UUID.randomUUID();
        claim(old);
        jdbc.sql("UPDATE generation_jobs SET status = 'QUEUED', lease_owner = NULL, lease_expires_at = NULL")
                .update();
        UUID current = UUID.randomUUID();
        claim(current);

        assertThat(store.finish(id, old, new JobOutcome.Succeeded(null), 3)).isFalse();
        assertThat(store.renew(id, old, LEASE)).isFalse();
        assertThat(row(id)).containsEntry("status", "RUNNING").containsEntry("lease_owner", current)
                .containsEntry("attempts", 2);
    }

    @Test
    void afterTheDeadlineTheOwnerCanNeitherRenewNorFinish() {
        UUID id = queue("one");
        UUID owner = UUID.randomUUID();
        claim(owner);
        expireDeadline(id);

        assertThat(store.renew(id, owner, LEASE)).isFalse();
        assertThat(store.finish(id, owner, new JobOutcome.Succeeded(null), 3)).isFalse();
        assertThat(row(id)).containsEntry("status", "RUNNING");
    }

    @Test
    void aRetryQueuesTheJobAgainUntilTheThirdAttemptFails() {
        UUID id = queue("one");
        for (int attempt = 1; attempt <= 3; attempt++) {
            UUID owner = UUID.randomUUID();
            assertThat(claim(owner).orElseThrow().attempts()).isEqualTo(attempt);
            assertThat(store.finish(id, owner, new JobOutcome.Retry("BAD_OUTPUT", input("{\"gate\":\"schema\"}")), 3))
                    .isTrue();
            assertThat(row(id)).containsEntry("status", attempt < 3 ? "QUEUED" : "FAILED")
                    .containsEntry("error_code", attempt < 3 ? null : "BAD_OUTPUT");
        }

        assertThat(claim(UUID.randomUUID())).isEmpty();
        assertThat(row(id).get("error_details").toString()).contains("schema");
    }

    @Test
    void aFailureThatCannotBeRetriedEndsTheJobAtOnce() {
        UUID id = queue("one");
        UUID owner = UUID.randomUUID();
        claim(owner);

        assertThat(store.finish(id, owner, new JobOutcome.Failed("REFUSED", null), 3)).isTrue();

        assertThat(row(id)).containsEntry("status", "FAILED").containsEntry("error_code", "REFUSED")
                .containsEntry("attempts", 1);
    }

    private UUID queue(String key) {
        return jobs.submit(ann, JobKind.GENERATE, input("{}"), key).job().id();
    }

    private Optional<Job> claim(UUID owner) {
        return store.claim(KINDS, owner, LEASE, 3);
    }

    private void expireDeadline(UUID id) {
        jdbc.sql("UPDATE generation_jobs SET deadline_at = now() - interval '1 second' WHERE id = ?").param(id)
                .update();
    }

    private Map<String, Object> row(UUID id) {
        return jdbc.sql("SELECT * FROM generation_jobs WHERE id = ?").param(id).query().singleRow();
    }
}
