package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.shared.error.ApiException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** A unit is reserved with the job or not at all, and never more units than the limit. */
@SpringBootTest(properties = {"quest-engine.jobs.sweep=1h",
        "quest-engine.ai.models.[anthropic/placeholder-model].plans-per-month=2"})
@Import(PostgresContainer.class)
class AllowanceReserveIT {

    @Autowired
    private JobService jobs;
    @Autowired
    private Allowances allowances;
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
        Jobs.assertCountersMatchJobs(jdbc);
        Jobs.clear(jdbc);
    }

    @Test
    void aJobReservesOneUnitOfItsModelsAllowanceForTheMonth() {
        Job job = submit(ann, "k1").job();

        assertThat(job.model()).isEqualTo("anthropic/placeholder-model");
        Map<String, Object> row = jdbc.sql("SELECT * FROM ai_allowances").query().singleRow();
        assertThat(row).containsEntry("user_id", ann).containsEntry("model", "anthropic/placeholder-model")
                .containsEntry("reserved", 1).containsEntry("used", 0);
        assertThat(((java.sql.Date) row.get("period_start")).toLocalDate())
                .isEqualTo(LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1));
    }

    @Test
    void pastTheLimitARequestIsRefusedWithTheResetTimeAndLeavesNoJob() {
        submit(ann, "k1");
        submit(ann, "k2");

        assertExhausted(() -> submit(ann, "k3"));

        assertThat(count("generation_jobs")).isEqualTo(2);
        // A repeat is not a new request, so it is answered even now, and another user has their own allowance.
        assertThat(submit(ann, "k2").created()).isFalse();
        assertThat(submit(Jobs.user(jdbc, "bob"), "k1").created()).isTrue();
    }

    @Test
    void anotherModelHasItsOwnAllowance() {
        submit(ann, "k1");
        submit(ann, "k2");

        transaction.executeWithoutResult(status -> {
            UUID other = allowances.current(ann, "other-model");
            allowances.reserve(other, 1);
            assertThat(jdbc.sql("SELECT reserved FROM ai_allowances WHERE id = ?").param(other)
                    .query(Integer.class).single()).isEqualTo(1);
            status.setRollbackOnly();
        });
    }

    @Test
    void aKeyUsedForSomethingElseChargesNothing() {
        submit(ann, "k1");

        assertThatThrownBy(() -> jobs.submit(ann, JobKind.REPLAN, input("{}"), "k1"))
                .isInstanceOf(ApiException.class);

        assertThat(reserved()).isEqualTo(1);
    }

    @Test
    void aCallerThatRollsBackLeavesNeitherJobNorReservation() {
        transaction.executeWithoutResult(status -> {
            submit(ann, "k1");
            status.setRollbackOnly();
        });

        assertThat(count("generation_jobs")).isZero();
        assertThat(count("ai_allowances")).isZero();
    }

    @Test
    void aRefusalRollsBackWhatTheCallerDidToo() {
        submit(ann, "k1");
        submit(ann, "k2");

        assertExhausted(() -> transaction.executeWithoutResult(status -> {
            jdbc.sql("UPDATE users SET username = 'changed'").update();
            submit(ann, "k3");
        }));

        assertThat(jdbc.sql("SELECT username FROM users").query(String.class).single()).isEqualTo("ann");
    }

    @Test
    void twentySimultaneousRequestsForTheLastUnitMakeOneJob() throws Exception {
        submit(ann, "first");

        List<Object> results = twentyAtOnce(i -> "k" + i);

        assertThat(results).filteredOn(JobService.Submission.class::isInstance).hasSize(1);
        assertThat(results).filteredOn(ApiException.class::isInstance).hasSize(19)
                .allSatisfy(ex -> assertThat(((ApiException) ex).error().code()).isEqualTo("ALLOWANCE_EXHAUSTED"));
        assertThat(count("generation_jobs")).isEqualTo(2);
        assertThat(reserved()).isEqualTo(2);
    }

    @Test
    void twentySimultaneousRepeatsReserveOnce() throws Exception {
        List<Object> results = twentyAtOnce(i -> "same");

        assertThat(results).hasSize(20).allSatisfy(
                result -> assertThat(result).isInstanceOf(JobService.Submission.class));
        assertThat(count("generation_jobs")).isEqualTo(1);
        assertThat(reserved()).isEqualTo(1);
    }

    @Test
    void aNewMonthStartsAgainAndLeavesTheOldOneAlone() {
        submit(ann, "k1");
        submit(ann, "k2");
        jdbc.sql("UPDATE ai_allowances SET period_start = period_start - interval '1 month'").update();

        assertThat(submit(ann, "k3").created()).isTrue();

        assertThat(jdbc.sql("SELECT reserved FROM ai_allowances ORDER BY period_start").query(Integer.class).list())
                .containsExactly(2, 1);
    }

    @Test
    void anAllowanceIsOnlyTouchedInsideATransaction() {
        assertThatThrownBy(() -> allowances.current(ann, "m")).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> allowances.reserve(UUID.randomUUID(), 1))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private interface Key {
        String of(int i);
    }

    /** What each call returned, or the failure it threw. */
    private List<Object> twentyAtOnce(Key key) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(20)) {
            List<Future<Object>> calls = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                String mine = key.of(i);
                calls.add(threads.submit(() -> {
                    start.await();
                    try {
                        return submit(ann, mine);
                    } catch (RuntimeException ex) {
                        return ex;
                    }
                }));
            }
            start.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> call : calls) {
                results.add(call.get(30, TimeUnit.SECONDS));
            }
            return results;
        }
    }

    private static void assertExhausted(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        Instant reset = YearMonth.now(ZoneOffset.UTC).plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, ex -> {
            assertThat(ex.status().value()).isEqualTo(429);
            assertThat(ex.error().code()).isEqualTo("ALLOWANCE_EXHAUSTED");
            assertThat(ex.error().details()).containsEntry("resetsAt", reset.toString());
        });
    }

    private JobService.Submission submit(UUID user, String key) {
        return jobs.submit(user, JobKind.GENERATE, input("{}"), key);
    }

    private int reserved() {
        return jdbc.sql("SELECT reserved FROM ai_allowances").query(Integer.class).single();
    }

    private int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }
}
