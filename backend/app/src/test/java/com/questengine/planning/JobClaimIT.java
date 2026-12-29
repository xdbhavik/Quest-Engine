package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronizationManager;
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
        Jobs.clearJobs(jdbc);
        jdbc.sql("DELETE FROM roadmap_versions").update();
        jdbc.sql("DELETE FROM roadmaps").update();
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
    void theNextAttemptGetsTheErrorsOfTheLastDraftAndTheyGoWhenTheJobEnds() {
        UUID id = queue("one");
        retry(id, null);
        assertThat(retry(id, "{\"gate\":\"schema\"}")).as("a first failure without details").isNull();
        UUID owner = UUID.randomUUID();
        assertThat(claim(owner).orElseThrow().retryErrors()).isEqualTo(input("{\"gate\":\"schema\"}"));

        store.finish(id, owner, new JobOutcome.Succeeded(null), 3);

        assertThat(row(id)).containsEntry("status", "SUCCEEDED").containsEntry("retry_errors", null);
    }

    @Test
    void aFailureWithoutDetailsKeepsTheErrorsBeforeIt() {
        UUID id = queue("one");
        retry(id, "{\"gate\":\"graph\"}");

        assertThat(retry(id, null)).isEqualTo(input("{\"gate\":\"graph\"}"));
        assertThat(store.find(id).orElseThrow().retryErrors()).isEqualTo(input("{\"gate\":\"graph\"}"));
        assertThat(retry(id, null)).isEqualTo(input("{\"gate\":\"graph\"}"));
        assertThat(row(id)).containsEntry("status", "FAILED").containsEntry("retry_errors", null);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 3})
    void theErrorsOutliveALostWorkerOnlyWhileTheJobIsOpen(int maxAttempts) {
        for (String how : List.of("recover", "release")) {
            Jobs.clearJobs(jdbc);
            UUID id = queue(how);
            UUID owner = UUID.randomUUID();
            claim(owner);
            jdbc.sql("UPDATE generation_jobs SET retry_errors = '{\"a\": 1}', lease_expires_at = now()").update();

            if (how.equals("recover")) {
                store.recover(maxAttempts);
            } else {
                store.release(id, owner, maxAttempts);
            }

            assertThat(row(id)).as(how).containsEntry("status", maxAttempts == 1 ? "FAILED" : "QUEUED");
            assertThat(row(id).get("retry_errors") == null).as(how).isEqualTo(maxAttempts == 1);
        }
    }

    @Test
    void theErrorsGoWhenTheJobTimesOut() {
        UUID id = queue("one");
        retry(id, "{\"gate\":\"graph\"}");
        expireDeadline(id);

        store.timeOut();

        assertThat(row(id)).containsEntry("error_code", "TIMED_OUT").containsEntry("retry_errors", null);
    }

    /** Runs one failing attempt and returns the errors it was given. */
    private JsonNode retry(UUID id, String details) {
        UUID owner = UUID.randomUUID();
        Job job = claim(owner).orElseThrow();
        assertThat(store.finish(id, owner, new JobOutcome.Retry("BAD", details == null ? null : input(details)), 3))
                .isTrue();
        return job.retryErrors();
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

    @Test
    void theResultIsSavedWithTheJobStillLockedAndCommittedWithItsStatus() throws Exception {
        UUID id = queue("one");
        UUID owner = UUID.randomUUID();
        claim(owner);

        assertThat(store.finish(id, owner, new JobOutcome.Succeeded(() -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            // Another transaction, such as the sweeper's, cannot touch the job meanwhile.
            try (ExecutorService other = Executors.newSingleThreadExecutor()) {
                Future<List<UUID>> free = other.submit(() -> jdbc.sql(
                        "SELECT id FROM generation_jobs FOR UPDATE SKIP LOCKED").query(UUID.class).list());
                assertThat(free.get(10, TimeUnit.SECONDS)).isEmpty();
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
            return version();
        }), 3)).isTrue();

        assertThat(row(id)).containsEntry("status", "SUCCEEDED").containsEntry("result_version_id",
                jdbc.sql("SELECT id FROM roadmap_versions").query(UUID.class).single());
    }

    @Test
    void aLateWorkerSavesNothing() {
        UUID id = queue("one");
        UUID owner = UUID.randomUUID();
        claim(owner);
        JobOutcome late = new JobOutcome.Succeeded(() -> {
            throw new AssertionError("A late worker must not save");
        });

        assertThat(store.finish(id, UUID.randomUUID(), late, 3)).isFalse();
        expireDeadline(id);
        assertThat(store.finish(id, owner, late, 3)).isFalse();
    }

    @Test
    void aSaveThatFailsWritesNeitherResultNorStatus() {
        UUID id = queue("one");
        UUID owner = UUID.randomUUID();
        claim(owner);
        Map<String, Object> claimed = row(id);

        assertThatThrownBy(() -> store.finish(id, owner, new JobOutcome.Succeeded(() -> {
            version();
            throw new IllegalStateException("half way");
        }), 3)).hasMessageContaining("half way");
        // A version that does not exist is refused when the status is set.
        assertThatThrownBy(() -> store.finish(id, owner, new JobOutcome.Succeeded(() -> {
            version();
            return UUID.randomUUID();
        }), 3)).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(row(id)).isEqualTo(claimed);
        assertThat(jdbc.sql("SELECT count(*) FROM roadmap_versions").query(Integer.class).single()).isZero();
    }

    @Test
    void anErrorThatCannotBeStoredIsReplacedRatherThanRefused() {
        UUID id = queue("one");
        UUID owner = UUID.randomUUID();
        claim(owner);
        ObjectNode details = JsonNodeFactory.instance.objectNode();
        details.putArray("at").add("a\0b");

        assertThat(store.finish(id, owner, new JobOutcome.Failed("X".repeat(65), details), 3)).isTrue();

        assertThat(row(id)).containsEntry("error_code", "INVALID_ERROR_CODE").containsEntry("error_details", null);
        assertThat(new JobOutcome.Retry("X".repeat(64), null).errorCode()).hasSize(64);
        assertThat(new JobOutcome.Retry("A\0", null).errorCode()).isEqualTo("INVALID_ERROR_CODE");
        ObjectNode named = JsonNodeFactory.instance.objectNode().put("a\0b", 1);
        assertThat(new JobOutcome.Retry("A", named).errorDetails()).isNull();
    }

    private UUID version() {
        UUID roadmap = jdbc.sql("INSERT INTO roadmaps (owner_id, title) VALUES (?, 'Chess') RETURNING id")
                .param(ann).query(UUID.class).single();
        return jdbc.sql("INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) VALUES (?, 1, 'AI') "
                + "RETURNING id").param(roadmap).query(UUID.class).single();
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
