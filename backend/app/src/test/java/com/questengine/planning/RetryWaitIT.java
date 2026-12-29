package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.shared.error.ApiException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/** What a provider that is busy or turns a request away costs, and the wait before the next attempt (task 2.4.4). */
class RetryWaitIT extends OwnKeyJobs {

    @Autowired
    private JobSweeper sweeper;

    @ParameterizedTest
    @EnumSource(KeySource.class)
    void aBurstOfRefusalsLeavesTodaysCostAtZero(KeySource source) throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        stub.replies(429, "{}");
        for (int i = 0; i < 5; i++) {
            UUID job = source == KeySource.OWN ? queueOwn(ann, CLAUDE) : queueOurs(ann);
            attempt();
            attempt();
            attempt();
            assertFailed(job, "MODEL_BUSY");
        }

        assertThat(stub.received()).hasSize(15);
        // At their most these would have cost 1.425 dollars, of a limit of one.
        assertThat(cost()).isEqualByComparingTo("0");
        assertThat(queueOurs(bob)).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 402, 403})
    void aRequestThatIsTurnedAwayCostsNothing(int status) throws Exception {
        stub.replies(status, "{}");
        queueOurs(ann);

        attempt();

        assertThat(cost()).isEqualByComparingTo("0");
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 503, 529, 408, 400})
    void whatMayHaveBeenWorkedOnKeepsTheMostItMayCost(int status) throws Exception {
        stub.replies(status, "{}");
        queueOurs(ann);

        attempt();

        assertThat(cost()).isEqualByComparingTo("0.095");
    }

    @Test
    void aWaitingJobIsNotClaimedEarlyAndTheNextWaitIsLonger() throws Exception {
        stub.replies(503, "{}");
        UUID job = queueOurs(ann);

        attempt();

        assertThat(job(job)).containsEntry("status", "QUEUED").containsEntry("attempts", 1);
        assertWaits(job, 5);
        assertThat(tryClaim()).isEmpty();
        // Another job does not wait with it.
        UUID other = queueOurs(bob);
        assertThat(tryClaim()).get().extracting(Job::id).isEqualTo(other);
        assertThat(tryClaim()).isEmpty();

        pass(job, 4);
        assertThat(tryClaim()).isEmpty();
        pass(job, 1);
        Job second = tryClaim().orElseThrow();
        assertThat(second.id()).isEqualTo(job);
        assertThat(job(job)).containsEntry("not_before", null).containsEntry("attempts", 2);
        store.finish(second.id(), second.leaseOwner(), handler.handle(second), 3);
        assertWaits(job, 20);

        // The last one ends it, with nothing to wait for.
        attempt();
        assertFailed(job, "MODEL_ERROR");
        assertThat(job(job)).containsEntry("not_before", null);
    }

    @Test
    void theProviderCanAskForALongerWaitUpToALimit() throws Exception {
        for (int[] asked : new int[][] {{2, 5}, {40, 40}, {3600, 60}}) {
            stub.replies(exchange -> {
                exchange.getResponseHeaders().set("Retry-After", Integer.toString(asked[0]));
                StubProvider.json(429, "{}").send(exchange);
            });
            UUID job = queueOurs(ann);
            attempt();
            assertWaits(job, asked[1]);
            Jobs.clearJobs(jdbc);
        }
    }

    @Test
    void theWaitAlwaysLeavesTimeForAnotherCallBeforeTheDeadline() throws Exception {
        stub.replies(exchange -> {
            exchange.getResponseHeaders().set("Retry-After", "60");
            StubProvider.json(429, "{}").send(exchange);
        });
        UUID job = queueOurs(ann);
        jdbc.sql("UPDATE generation_jobs SET deadline_at = now() + interval '45 seconds'").update();

        attempt();

        assertWaits(job, 20);

        // With less time left than a call needs it does not wait at all.
        UUID late = queueOurs(bob);
        Job claimed = claimOf(late);
        JobOutcome outcome = handler.handle(claimed);
        jdbc.sql("UPDATE generation_jobs SET deadline_at = now() + interval '10 seconds' WHERE id = ?").param(late)
                .update();
        store.finish(late, claimed.leaseOwner(), outcome, 3);
        assertThat(tryClaim()).get().extracting(Job::id).isEqualTo(late);
    }

    @Test
    void anAnswerThatIsOfNoUseIsTriedAgainAtOnce() throws Exception {
        stub.replies(200, "{}");
        UUID job = queueOurs(ann);

        attempt();

        assertThat(job(job)).containsEntry("status", "QUEUED").containsEntry("not_before", null);
    }

    @Test
    void aWaitingJobKeepsItsAllowanceAndItsPartOfTheSpendLimitUntilTheSweeperEndsIt() throws Exception {
        stub.replies(429, "{}");
        UUID job = queueOurs(ann);
        attempt();

        assertThat(jdbc.sql("SELECT reserved FROM ai_allowances").query(Integer.class).single()).isOne();
        Jobs.assertCountersMatchJobs(jdbc);
        // The two attempts it has left may cost 0.19 of one dollar, so that 0.65 more leaves no room for 0.285.
        jdbc.sql("UPDATE ai_usage SET cost = 0.65").update();
        assertThat(refusal(bob)).isEqualTo("GENERATION_UNAVAILABLE");

        jdbc.sql("UPDATE generation_jobs SET deadline_at = now()").update();
        jdbc.sql("UPDATE shedlock SET lock_until = now() AT TIME ZONE 'UTC' WHERE name = 'job-sweeper'").update();
        sweeper.sweep();

        assertFailed(job, "TIMED_OUT");
        assertThat(jdbc.sql("SELECT reserved FROM ai_allowances").query(Integer.class).single()).isZero();
        assertThat(queueOurs(bob)).as("0.65 and 0.285 fit").isNotNull();
    }

    private String refusal(UUID user) {
        try {
            queueOurs(user);
            return null;
        } catch (ApiException ex) {
            return ex.error().code();
        }
    }

    private BigDecimal cost() {
        return jdbc.sql("SELECT sum(cost) FROM ai_usage").query(BigDecimal.class).single();
    }

    private Optional<Job> tryClaim() {
        return store.claim(Set.of(JobKind.GENERATE), UUID.randomUUID(), Duration.ofMinutes(1), 3);
    }

    private Job claimOf(UUID job) {
        Job claimed = tryClaim().orElseThrow();
        assertThat(claimed.id()).isEqualTo(job);
        return claimed;
    }

    /** As the database's clock saw it when the attempt was recorded. */
    private void assertWaits(UUID job, int seconds) {
        assertThat(jdbc.sql("SELECT round(extract(epoch FROM not_before - updated_at)) FROM generation_jobs WHERE id = ?")
                .param(job).query(Integer.class).single()).isBetween(seconds - 1, seconds);
    }

    /** Some of the time to wait goes by. */
    private void pass(UUID job, int seconds) {
        jdbc.sql("UPDATE generation_jobs SET not_before = not_before - make_interval(secs => ?) WHERE id = ?")
                .params(seconds, job).update();
    }
}
