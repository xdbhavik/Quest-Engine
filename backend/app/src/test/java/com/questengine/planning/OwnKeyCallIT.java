package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.shared.error.ApiException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Whose key a call is made with (task 2.4b.3). */
@ExtendWith(OutputCaptureExtension.class)
class OwnKeyCallIT extends OwnKeyJobs {

    @Test
    void eachJobIsPaidForWithTheKeyOfItsOwnUser() throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        saveKey(bob, AiProvider.ANTHROPIC, "key-of-bob");
        List<UUID> made = List.of(queueOwn(ann, CLAUDE), queueOwn(bob, CLAUDE), queueOurs(ann));

        attempt();
        attempt();
        attempt();

        assertThat(keysUsed()).containsExactly("key-of-ann", "key-of-bob", "key-of-ours");
        assertThat(made).allSatisfy(job -> assertThat(job(job)).containsEntry("status", "SUCCEEDED"));
        assertThat(jdbc.sql("SELECT r.owner_id FROM generation_jobs j JOIN roadmap_versions v ON v.id = "
                        + "j.result_version_id JOIN roadmaps r ON r.id = v.roadmap_id WHERE r.owner_id = j.user_id")
                .query(UUID.class).list()).containsExactlyInAnyOrder(ann, bob, ann);
    }

    @Test
    void theModelIsTheOneTheUserChoseWithTheKeyForItsProvider() throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "claude-key");
        saveKey(ann, AiProvider.GROQ, "groq-key");
        stub.replies(200, ProviderAnswers.answer(AiProvider.GROQ, Drafts.valid().toString(), "stop"));
        UUID job = queueOwn(ann, GROQ);

        attempt();

        assertThat(keysUsed()).containsExactly("groq-key");
        assertThat(job(job)).containsEntry("status", "SUCCEEDED").containsEntry("model", GROQ);
    }

    @Test
    void aRowCopiedToAnotherUserPaysForNothing(CapturedOutput output) throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        jdbc.sql("INSERT INTO user_api_keys (user_id, provider, ciphertext, nonce, secret_version) "
                + "SELECT ?, provider, ciphertext, nonce, secret_version FROM user_api_keys").param(bob).update();
        UUID job = queueOwn(bob, CLAUDE);

        attempt();

        assertFailed(job, "OWN_KEY_UNREADABLE");
        assertThat(stub.received()).isEmpty();
        assertCostNothing(job);
        assertThat(output.getAll()).contains("cannot be decrypted").doesNotContain("key-of-ann");
    }

    @Test
    void aKeyRemovedWhileTheJobWaitsFailsItAndOursDoesNotStepIn() throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        saveKey(bob, AiProvider.ANTHROPIC, "key-of-bob");
        UUID job = queueOwn(ann, CLAUDE);
        keys.remove(ann, AiProvider.ANTHROPIC);

        attempt();

        assertFailed(job, "OWN_KEY_MISSING");
        assertThat(stub.received()).isEmpty();
        assertCostNothing(job);
    }

    @Test
    void aReplacedKeyIsUsedFromTheNextAttempt() throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "old-key");
        UUID job = queueOwn(ann, CLAUDE);
        stub.replies(503, "{}");
        attempt();
        saveKey(ann, AiProvider.ANTHROPIC, "new-key");
        attempt();
        keys.remove(ann, AiProvider.ANTHROPIC);
        attempt();

        assertThat(keysUsed()).containsExactly("old-key", "new-key");
        assertFailed(job, "OWN_KEY_MISSING");
    }

    /** As after someone withdraws a provider whose terms turned out not to allow this. */
    @Test
    void aProviderSwitchedOffMeanwhileIsNotCalled() throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        UUID job = queueOwn(ann, CLAUDE);
        jdbc.sql("UPDATE generation_jobs SET model = 'openai/not-switched-on'").update();

        attempt();

        assertFailed(job, "OWN_KEYS_UNAVAILABLE");
        assertThat(stub.received()).isEmpty();
    }

    @Test
    void aWorkerThatLostTheJobGetsNoKey() throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        queueOwn(ann, CLAUDE);
        Job lost = claim();
        store.release(lost.id(), lost.leaseOwner(), 3);
        Job held = claim();

        assertThat(handler.handle(lost)).isEqualTo(new JobOutcome.Failed("OWN_KEY_MISSING", null));
        assertThat(stub.received()).isEmpty();
        handler.handle(held);
        assertThat(keysUsed()).containsExactly("key-of-ann");
    }

    /** One worker thread, so that whatever a call left behind on it would be there for the next user. */
    @Test
    void nothingOfOneUsersCallIsLeftForTheNextOnTheSameThread() throws Exception {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        saveKey(bob, AiProvider.ANTHROPIC, "key-of-bob");
        String fine = ProviderAnswers.answer(AiProvider.ANTHROPIC, Drafts.valid().toString(), "end_turn");
        CountDownLatch end = new CountDownLatch(1);
        StubProvider.Reply silence = exchange -> {
            try {
                end.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        };
        StubProvider.Reply cutShort = exchange -> {
            exchange.sendResponseHeaders(200, 1000);
            exchange.getResponseBody().write("{".getBytes(StandardCharsets.UTF_8));
        };
        List<StubProvider.Reply> replies = List.of(StubProvider.json(200, fine), StubProvider.json(401, "{}"),
                StubProvider.json(500, "{}"), cutShort, silence);

        try (ExecutorService worker = Executors.newSingleThreadExecutor()) {
            for (StubProvider.Reply reply : replies) {
                UUID anns = queueOwn(ann, CLAUDE);
                if (reply == silence) {
                    // The least time that a call is made with, so that this takes some ten seconds.
                    jdbc.sql("UPDATE generation_jobs SET deadline_at = clock_timestamp() + interval '36 seconds' "
                            + "WHERE id = ?").param(anns).update();
                }
                stub.replies(reply);
                run(worker).get(30, TimeUnit.SECONDS);
                bobIsServedWithHisOwn(worker, fine);
            }
            // Interrupted, as when the lease is lost.
            queueOwn(ann, CLAUDE);
            stub.replies(silence);
            Thread[] thread = new Thread[1];
            worker.submit(() -> thread[0] = Thread.currentThread()).get(10, TimeUnit.SECONDS);
            Future<?> cut = run(worker);
            Await.until("the call", () -> !stub.received().isEmpty());
            thread[0].interrupt();
            assertThatThrownBy(() -> cut.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(InterruptedException.class);
            bobIsServedWithHisOwn(worker, fine);
        } finally {
            end.countDown();
        }
    }

    /** Ann's call has just ended somehow on this thread. Now it is Bob's turn. */
    private void bobIsServedWithHisOwn(ExecutorService worker, String fine) throws Exception {
        assertThat(keysUsed()).containsExactly("key-of-ann");
        stub.received().clear();
        // Only so that the next claim is Bob's.
        jdbc.sql("UPDATE generation_jobs SET status = 'FAILED', error_code = 'TEST', lease_owner = NULL, "
                + "lease_expires_at = NULL, retry_errors = NULL, not_before = NULL WHERE user_id = ? AND status IN ('QUEUED', 'RUNNING')")
                .param(ann).update();
        stub.replies(200, fine);
        UUID bobs = queueOwn(bob, CLAUDE);
        run(worker).get(30, TimeUnit.SECONDS);
        assertThat(keysUsed()).containsExactly("key-of-bob");
        assertThat(job(bobs)).containsEntry("status", "SUCCEEDED");
        stub.received().clear();
    }

    private Future<?> run(ExecutorService worker) {
        return worker.submit(() -> {
            attempt();
            return null;
        });
    }

    @Test
    void onlyWhatIsOfferedCanBeChosen() {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        for (String model : new String[] {null, "", "anthropic/other", "openai/not-switched-on",
                "anthropic/placeholder-model"}) {
            assertRefused(400, "MODEL_NOT_SUPPORTED", KeySource.OWN, model);
        }
        assertRefused(400, "MODEL_NOT_SUPPORTED", KeySource.OURS, GROQ);
        assertRefused(409, "OWN_KEY_MISSING", KeySource.OWN, GROQ);
        assertThat(jdbc.sql("SELECT count(*) FROM generation_jobs").query(Integer.class).single()).isZero();
        assertThat(jobs.submit(ann, JobKind.GENERATE, input(), "k", KeySource.OURS, CLAUDE).job().keySource())
                .isEqualTo(KeySource.OURS);
    }

    @Test
    void aRepeatedRequestGetsItsJobEvenWithoutTheKeyButNotWithAnotherChoice() {
        saveKey(ann, AiProvider.ANTHROPIC, "key-of-ann");
        saveKey(ann, AiProvider.GROQ, "key-of-ann");
        UUID first = queueOwn(ann, CLAUDE, "k").job().id();
        keys.remove(ann, AiProvider.ANTHROPIC);

        assertThat(queueOwn(ann, CLAUDE, "k")).satisfies(again -> {
            assertThat(again.created()).isFalse();
            assertThat(again.job().id()).isEqualTo(first);
        });
        assertThatThrownBy(() -> queueOwn(ann, GROQ, "k")).isInstanceOfSatisfying(ApiException.class,
                ex -> assertThat(ex.error().code()).isEqualTo("CONFLICT"));
        assertThatThrownBy(() -> jobs.submit(ann, JobKind.GENERATE, input(), "k", KeySource.OURS, null))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.error().code()).isEqualTo("CONFLICT"));
    }

    private void assertRefused(int status, String code, KeySource source, String model) {
        assertThatThrownBy(() -> jobs.submit(ann, JobKind.GENERATE, input(), UUID.randomUUID().toString(), source,
                model)).as(model).isInstanceOfSatisfying(ApiException.class, ex -> {
                    assertThat(ex.status().value()).isEqualTo(status);
                    assertThat(ex.error().code()).isEqualTo(code);
                });
    }

    private void assertCostNothing(UUID job) {
        assertThat(jdbc.sql("SELECT key_source || ' ' || tokens_in || ' ' || tokens_out || ' ' || cost FROM ai_usage "
                + "WHERE job_id = ?").param(job).query(String.class).single()).isEqualTo("OWN 0 0 0.000000");
    }
}
