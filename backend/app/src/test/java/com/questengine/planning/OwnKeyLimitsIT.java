package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.shared.error.ApiException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;

/** What jobs with a user's own key are counted against, and what their failures lead to (task 2.4b.4). */
@Import(OwnKeyLimitsIT.Announced.class)
class OwnKeyLimitsIT extends OwnKeyJobs {

    @Autowired
    private Heard heard;
    @Autowired
    private JobSweeper sweeper;

    static class Heard {

        private final List<PlanGenerated> events = new CopyOnWriteArrayList<>();

        @EventListener
        void on(PlanGenerated event) {
            events.add(event);
        }
    }

    @Autowired
    private OwnKeyStore stored;

    @TestConfiguration(proxyBeanMethods = false)
    static class Announced {

        @Bean
        Heard heard() {
            return new Heard();
        }
    }

    @Test
    void twentyRequestsAtOnceMakeOneJob() throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        saveKey(ann, AiProvider.GROQ, "key-of-ann");
        CyclicBarrier start = new CyclicBarrier(20);
        List<Future<String>> calls = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(20)) {
            for (int i = 0; i < 20; i++) {
                String model = i % 2 == 0 ? CLAUDE : GROQ;
                calls.add(threads.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    try {
                        queueOwn(ann, model);
                        return "made";
                    } catch (ApiException ex) {
                        return ex.error().code();
                    }
                }));
            }
            List<String> answers = new ArrayList<>();
            for (Future<String> call : calls) {
                answers.add(call.get(60, TimeUnit.SECONDS));
            }
            assertThat(answers).filteredOn("made"::equals).hasSize(1);
            assertThat(answers).filteredOn("OWN_KEY_BUSY"::equals).hasSize(19);
        }
        assertThat(count("generation_jobs")).isOne();
    }

    @Test
    void theDayHasALimitForEachProviderThatANewKeyDoesNotLift() throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        saveKey(ann, AiProvider.GROQ, "key-of-ann");
        for (int i = 0; i < 10; i++) {
            end(queueOwn(ann, CLAUDE));
        }

        assertDayLimit(() -> queueOwn(ann, CLAUDE));
        saveKey(ann, AiProvider.ANTHROPIC, "another-key");
        assertDayLimit(() -> queueOwn(ann, CLAUDE));
        assertThat(count("generation_jobs")).as("a refused job leaves nothing").isEqualTo(10);

        end(queueOwn(ann, GROQ));
        saveKey(bob, AiProvider.ANTHROPIC, "key-of-bob");
        queueOwn(bob, CLAUDE);
        queueOurs(ann);
        // Tomorrow, as seen from there.
        jdbc.sql("UPDATE generation_jobs SET created_at = created_at - interval '1 day'").update();
        queueOwn(ann, CLAUDE);
    }

    @Test
    void anUnfinishedJobFromYesterdayStillHoldsUpTheNext() {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        queueOwn(ann, CLAUDE);
        jdbc.sql("UPDATE generation_jobs SET created_at = created_at - interval '1 day'").update();

        assertThatThrownBy(() -> queueOwn(ann, CLAUDE)).isInstanceOfSatisfying(ApiException.class, ex -> {
            assertThat(ex.status().value()).isEqualTo(409);
            assertThat(ex.error().code()).isEqualTo("OWN_KEY_BUSY");
        });
    }

    /** The model of the first request has left the settings by the time that the client asks again. */
    @Test
    void aRepeatGetsItsJobAfterAChangeOfSettingsAndANewRequestDoesNot() {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        UUID own = queueOwn(ann, CLAUDE, "own").job().id();
        UUID ours = jobs.submit(ann, JobKind.GENERATE, input(), "ours", KeySource.OURS, CLAUDE).job().id();
        jdbc.sql("UPDATE generation_jobs SET model = 'openai/gone'").update();

        for (JobService.Submission again : List.of(queueOwn(ann, "openai/gone", "own"),
                jobs.submit(ann, JobKind.GENERATE, input(), "ours", KeySource.OURS, "openai/gone"),
                jobs.submit(ann, JobKind.GENERATE, input(), "ours", KeySource.OURS, null),
                jobs.submit(ann, JobKind.GENERATE, input(), "ours"))) {
            assertThat(again.created()).isFalse();
            assertThat(again.job().id()).isEqualTo(again.job().keySource() == KeySource.OWN ? own : ours);
        }

        assertThatThrownBy(() -> queueOwn(ann, "openai/gone", "another")).isInstanceOfSatisfying(ApiException.class,
                ex -> assertThat(ex.error().code()).isEqualTo("MODEL_NOT_SUPPORTED"));
        assertThatThrownBy(() -> queueOwn(bob, "openai/gone", "own")).as("the job of another")
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.error().code()).isEqualTo("MODEL_NOT_SUPPORTED"));
        assertThat(count("generation_jobs")).isEqualTo(2);
    }

    @Test
    void ourAllowanceAndSpendLimitAreNotTouchedAndDoNotHoldItBack() throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        saveKey(bob, AiProvider.ANTHROPIC, "key-of-bob");
        UUID anns = queueOwn(ann, CLAUDE);
        attempt();
        assertThat(job(anns)).containsEntry("status", "SUCCEEDED").containsEntry("allowance_id", null);
        assertThat(count("ai_allowances")).isZero();
        assertThat(jdbc.sql("SELECT key_source || ' ' || outcome || ' ' || tokens_in || ' ' || tokens_out || ' ' || cost "
                + "FROM ai_usage").query(String.class).list()).containsExactly("OWN SUCCEEDED 120 45 0.000570");

        // A fortune of the user's own is nothing to us: the limit is one dollar a day.
        jdbc.sql("UPDATE ai_usage SET cost = 1000").update();
        UUID bobs = queueOwn(bob, CLAUDE);
        jdbc.sql("UPDATE generation_jobs SET attempt_cost_max = 1000 WHERE id = ?").param(bobs).update();
        // Each may cost 0.453.
        queueOurs(ann);
        queueOurs(ann);
        // Now ours is full, which does not hold back the user's own.
        assertThatThrownBy(() -> queueOurs(ann)).isInstanceOfSatisfying(ApiException.class,
                ex -> assertThat(ex.error().code()).isEqualTo("GENERATION_UNAVAILABLE"));
        queueOwn(ann, CLAUDE);
        Jobs.assertCountersMatchJobs(jdbc);
    }

    @ParameterizedTest
    @ValueSource(strings = {"lease", "deadline", "shutdown"})
    void aJobWithoutAllowanceEndsHoweverItEnds(String how) {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        UUID id = queueOwn(ann, CLAUDE);
        jdbc.sql("UPDATE generation_jobs SET attempts = 2").update();
        Job job = claim();
        switch (how) {
            case "lease" -> jdbc.sql("UPDATE generation_jobs SET lease_expires_at = now()").update();
            case "deadline" -> jdbc.sql("UPDATE generation_jobs SET deadline_at = now()").update();
            default -> store.release(id, job.leaseOwner(), 3);
        }

        jdbc.sql("UPDATE shedlock SET lock_until = now() AT TIME ZONE 'UTC' WHERE name = 'job-sweeper'").update();
        sweeper.sweep();

        assertThat(job(id)).containsEntry("status", "FAILED");
        assertThat(count("ai_allowances")).isZero();
        queueOwn(ann, CLAUDE);
    }

    @ParameterizedTest
    @CsvSource({"401, OWN_KEY_REFUSED, REFUSED", "402, OWN_KEY_NO_CREDIT, NO_CREDIT",
            "400, MODEL_REQUEST_REFUSED, ACTIVE"})
    void aFailingKeyFailsTheJobAtOnceAndIsMarkedAndOursIsNotTried(int status, String code, String mark)
            throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        saveKey(bob, AiProvider.ANTHROPIC, "key-of-bob");
        stub.replies(status, "{\"error\":\"made-up\"}");
        UUID job = queueOwn(ann, CLAUDE);

        attempt();

        assertFailed(job, code);
        assertThat(keysUsed()).containsExactly("key-of-ann");
        assertThat(statusOf(ann)).isEqualTo(mark);
        assertThat(statusOf(bob)).isEqualTo("ACTIVE");
        // Our key's failures keep their own names, and mark nobody's key.
        UUID ours = queueOurs(ann);
        attempt();
        assertThat(job(ours).get("error_code").toString()).startsWith("MODEL_");
        assertThat(statusOf(ann)).isEqualTo(mark);
    }

    @Test
    void aMarkedKeyCanBeTriedAgainAndAnAnswerClearsTheMark() throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        jdbc.sql("UPDATE user_api_keys SET status = 'NO_CREDIT'").update();
        queueOwn(ann, CLAUDE);

        attempt();

        assertThat(keysUsed()).containsExactly("key-of-ann");
        assertThat(statusOf(ann)).isEqualTo("ACTIVE");
    }

    @Test
    void aBusyProviderIsAskedAgainWithTheSameKeyAndMarksNothing() throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        stub.replies(429, "{}");
        UUID job = queueOwn(ann, CLAUDE);

        attempt();
        attempt();
        attempt();

        assertFailed(job, "MODEL_BUSY");
        assertThat(keysUsed()).containsExactly("key-of-ann", "key-of-ann", "key-of-ann");
        assertThat(statusOf(ann)).isEqualTo("ACTIVE");
    }

    @Test
    void aKeyReplacedDuringTheCallIsNotMarkedForTheOldOne() throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "old-key");
        stub.replies(exchange -> {
            KeyCipher cipher = OwnKeySecrets.cipher(1, OwnKeySecrets.ONE);
            stored.save(ann, AiProvider.ANTHROPIC,
                    cipher.seal(ann, AiProvider.ANTHROPIC, ProviderKey.of("new-key")),
                    stored.changes(ann, AiProvider.ANTHROPIC)).orElseThrow();
            StubProvider.json(401, "{}").send(exchange);
        });
        UUID job = queueOwn(ann, CLAUDE);

        attempt();

        assertFailed(job, "OWN_KEY_REFUSED");
        assertThat(statusOf(ann)).isEqualTo("ACTIVE");
    }

    @Test
    void aPlanMadeWithTheUsersKeyIsNeverAnnouncedForSharing() throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        heard.events.clear();
        queueOwn(ann, CLAUDE);
        attempt();
        assertThat(heard.events).isEmpty();

        UUID ours = queueOurs(ann);
        attempt();
        assertThat(heard.events).extracting(PlanGenerated::jobId).containsExactly(ours);
    }

    private void assertDayLimit(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, ex -> {
            assertThat(ex.status().value()).isEqualTo(429);
            assertThat(ex.error().code()).isEqualTo("OWN_KEY_DAY_LIMIT");
            assertThat(Instant.parse(ex.error().details().get("resetsAt").toString()))
                    .isBetween(Instant.now(), Instant.now().plusSeconds(24 * 3600 + 60));
        });
    }

    private void end(UUID job) {
        jdbc.sql("UPDATE generation_jobs SET status = 'FAILED', error_code = 'TEST' WHERE id = ?").param(job)
                .update();
    }

    private String statusOf(UUID user) {
        return keys.list(user).getFirst().status().name();
    }

    private int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }
}
