package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.shared.error.ApiException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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

/** One job for each request key of a user, however often and however fast the request is repeated. */
@SpringBootTest
@Import(PostgresContainer.class)
class JobSubmitIT {

    @Autowired
    private JobService jobs;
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
    void aNewRequestQueuesAJobWithADeadline() {
        JobService.Submission submission = jobs.submit(ann, JobKind.GENERATE, input("{\"goal\":\"chess\"}"), "k1");

        assertThat(submission.created()).isTrue();
        Job job = submission.job();
        assertThat(job.status()).isEqualTo(JobStatus.QUEUED);
        assertThat(job.attempts()).isZero();
        assertThat(Duration.between(job.createdAt(), job.deadlineAt())).isEqualTo(Duration.ofMinutes(3));
        assertThat(job.toString()).doesNotContain("chess");
    }

    @Test
    void aRepeatReturnsTheSameJobInWhateverStateItIs() {
        Job first = jobs.submit(ann, JobKind.GENERATE, input("{\"a\":1,\"b\":2}"), "k1").job();
        jdbc.sql("UPDATE generation_jobs SET status = 'FAILED', error_code = 'X'").update();

        // The same value written differently.
        JobService.Submission again = jobs.submit(ann, JobKind.GENERATE, input("{ \"b\": 2, \"a\": 1 }"), "k1");

        assertThat(again.created()).isFalse();
        assertThat(again.job().id()).isEqualTo(first.id());
        assertThat(again.job().status()).isEqualTo(JobStatus.FAILED);
        assertThat(count()).isOne();
    }

    @Test
    void aKeyUsedForSomethingElseIsAConflict() {
        jobs.submit(ann, JobKind.GENERATE, input("{\"a\":1}"), "k1");

        assertThatThrownBy(() -> jobs.submit(ann, JobKind.GENERATE, input("{\"a\":2}"), "k1"))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.status().value()).isEqualTo(409));
        assertThatThrownBy(() -> jobs.submit(ann, JobKind.REPLAN, input("{\"a\":1}"), "k1"))
                .isInstanceOf(ApiException.class);
        assertThat(count()).isOne();
    }

    @Test
    void anotherUsersKeyIsTheirOwn() {
        jobs.submit(ann, JobKind.GENERATE, input("{}"), "k1");

        assertThat(jobs.submit(Jobs.user(jdbc, "bob"), JobKind.GENERATE, input("{}"), "k1").created()).isTrue();
    }

    @Test
    void aMissingOrOverlongKeyIsRefused() {
        for (String key : new String[] {null, " ", "k".repeat(129)}) {
            assertThatThrownBy(() -> jobs.submit(ann, JobKind.GENERATE, input("{}"), key))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(count()).isZero();
    }

    @Test
    void aCallerThatRollsBackLeavesNoJob() {
        transaction.executeWithoutResult(status -> {
            jobs.submit(ann, JobKind.GENERATE, input("{}"), "k1");
            status.setRollbackOnly();
        });

        assertThat(count()).isZero();
    }

    @Test
    void twentySimultaneousRepeatsMakeOneJobAndOneCreator() throws Exception {
        ExecutorService threads = Executors.newFixedThreadPool(20);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<JobService.Submission>> calls = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                calls.add(threads.submit(() -> {
                    start.await();
                    return jobs.submit(ann, JobKind.GENERATE, input("{}"), "k1");
                }));
            }
            start.countDown();
            List<JobService.Submission> submissions = new ArrayList<>();
            for (Future<JobService.Submission> call : calls) {
                submissions.add(call.get(30, TimeUnit.SECONDS));
            }

            assertThat(submissions).filteredOn(JobService.Submission::created).hasSize(1);
            assertThat(submissions).extracting(submission -> submission.job().id()).containsOnly(
                    submissions.getFirst().job().id());
            assertThat(count()).isOne();
        } finally {
            threads.shutdownNow();
        }
    }

    private int count() {
        return jdbc.sql("SELECT count(*) FROM generation_jobs").query(Integer.class).single();
    }
}
