package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelAnswer.Finish;
import com.questengine.planning.ModelAnswer.NotAnswered;
import com.questengine.planning.ModelAnswer.Problem;
import com.questengine.planning.ModelAnswer.Tokens;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

/** A whole attempt with the real review around the draft (tasks 2.5.2 and 2.5.4). */
class ReviewedGenerationIT extends ReviewedJobs {

    private static final PlanRequest RUST = request("Learn Rust", null);

    @Autowired
    private OwnKeyStore ownKeys;
    @Autowired
    private KeyCipher cipher;
    @Autowired
    private CurrentVersions versions;

    @Test
    void theRequestIsCheckedBeforeTheDraftIsWrittenAndTheDraftBeforeItIsSaved() throws Exception {
        model.will(Findings.replies(Findings.CLEAR, Drafts.valid().toString(), Findings.CLEAR));
        UUID job = queue(RUST);

        attempt();

        assertThat(handler.enabled()).isTrue();
        assertThat(steps()).containsExactly(ModelStep.REQUEST_CHECK, ModelStep.DRAFT, ModelStep.DRAFT_CHECK);
        assertThat(model.calls().getLast().user()).contains("Do step 3.", "Read page 3", "Page 3", "wiki/P3");
        assertThat(job(job)).containsEntry("status", "SUCCEEDED")
                .containsEntry("safety_version", SafetyFixtures.version(1, true)).containsEntry("health_related", false);
        assertThat(count("roadmaps")).isOne();
        assertThat(usage()).containsExactly("SUCCEEDED 1200 520 0.006400 false");
        assertThat(versions.of("m").orElseThrow().safety()).isEqualTo(SafetyFixtures.version(1, true));
        Jobs.assertCountersMatchJobs(jdbc);
    }

    @Test
    void aRefusedRequestReachesNoGenerationAndGivesItsAllowanceBack() throws Exception {
        model.will(Findings.replies(Findings.of("NO", List.of("WEAPONS")), Drafts.valid().toString(), Findings.CLEAR));
        UUID job = queue(RUST);
        assertThat(reserved()).isOne();

        attempt();

        assertThat(steps()).containsExactly(ModelStep.REQUEST_CHECK);
        assertThat(job(job)).containsEntry("status", "FAILED").containsEntry("error_code", "REQUEST_NOT_ALLOWED");
        assertThat(reserved()).isZero();
        assertThat(usage()).containsExactly("FAILED 100 10 0.000200 false");
        assertThat(count("roadmaps")).isZero();
    }

    @Test
    void blockedContentInADraftEndsTheJobAtOnce() throws Exception {
        model.will(Findings.replies(Findings.CLEAR, Drafts.valid().toString(), Findings.of("NO", List.of("WEAPONS"))));
        UUID job = queue(RUST);

        attempt();

        assertThat(job(job)).containsEntry("status", "FAILED").containsEntry("error_code", "PLAN_NOT_ALLOWED")
                .containsEntry("attempts", 1);
        assertThat(job(job).get("error_details").toString()).contains("WEAPONS");
        assertThat(count("roadmaps")).isZero();
        assertThat(reserved()).isZero();
    }

    @Test
    void aHealthPlanIsSavedBehindTheDisclaimerAndNeverShared() throws Exception {
        model.will(Findings.replies(Findings.of("YES", List.of()), Drafts.valid().toString(), Findings.CLEAR));
        annShares();
        UUID job = queue(RUST);

        attempt();

        assertThat(job(job)).containsEntry("status", "SUCCEEDED")
                .containsEntry("safety_version", SafetyFixtures.version(1, true)).containsEntry("health_related", true)
                .containsEntry("health_notice", SafetyFixtures.PROFESSIONAL);
        assertThat(model.calls().get(1).user()).contains("healthLimits", "WEIGHT_LOSS");
        assertThat(jdbc.sql("""
                        SELECT n.title FROM nodes n WHERE NOT EXISTS
                            (SELECT 1 FROM edges e WHERE e.to_node_key = n.node_key AND e.version_id = n.version_id)
                        """).query(String.class).list()).containsExactly(SafetyFixtures.DISCLAIMER);
        assertThat(count("nodes")).isEqualTo(11);
        assertThat(count("plan_cache")).isZero();
    }

    /** Every way in which an attempt that found it can end before a plan is saved. */
    @Test
    void healthThatOneAttemptFoundIsNotForgottenByTheNext() throws Exception {
        String unsure = Findings.of("UNSURE", List.of());
        String valid = Drafts.valid().toString();
        List<FakeModel.Reply> first = List.of(
                Findings.replies(unsure, "not a plan", Findings.CLEAR),
                Findings.replies(unsure, valid, "It is safe."),
                call -> Findings.step(call) == ModelStep.DRAFT ? new NotAnswered(Problem.MODEL_BUSY)
                        : Findings.replies(unsure, valid, Findings.CLEAR).to(call),
                // Found only in the draft.
                Findings.replies(Findings.CLEAR, valid, Findings.of("UNSURE", List.of(), "WEIGHT_LOSS 20 20")));
        for (FakeModel.Reply failing : first) {
            account();
            annShares();
            model.will(failing);
            UUID job = queue(RUST);
            attempt();
            assertThat(job(job)).containsEntry("status", "QUEUED").containsEntry("health_related", true);

            model.will(Findings.replies(Findings.CLEAR, valid, Findings.CLEAR));
            attempt();

            assertThat(job(job)).containsEntry("status", "SUCCEEDED").containsEntry("health_related", true)
                    .containsEntry("health_notice", SafetyFixtures.PROFESSIONAL);
            assertThat(count("nodes")).isEqualTo(11);
            assertThat(count("plan_cache")).isZero();
        }
    }

    /** The first worker finds it too late to end the job itself, and the second has begun without knowing. */
    @Test
    void healthThatIsFoundAfterTheLeaseIsLostStillHolds() throws Exception {
        UUID id = queue(RUST);
        String valid = Drafts.valid().toString();
        List<Job> second = new ArrayList<>();
        model.will(call -> {
            if (second.isEmpty()) {
                jdbc.sql("UPDATE generation_jobs SET lease_expires_at = now() - interval '1 second'").update();
                store.recover(3);
                second.add(claim());
            }
            return Findings.replies(Findings.of("UNSURE", List.of()), valid, Findings.CLEAR).to(call);
        });
        Job lost = claim();
        assertThat(store.finish(id, lost.leaseOwner(), handler.handle(lost), 3)).isFalse();
        assertThat(job(id)).containsEntry("status", "RUNNING").containsEntry("health_related", true);

        Job unaware = second.getFirst();
        assertThat(unaware.healthRelated()).isFalse();
        model.will(Findings.replies(Findings.CLEAR, valid, Findings.CLEAR));
        assertThat(store.finish(id, unaware.leaseOwner(), handler.handle(unaware), 3)).isTrue();
        assertThat(job(id)).containsEntry("status", "QUEUED");
        assertThat(count("roadmaps")).isZero();

        attempt();
        assertThat(job(id)).containsEntry("status", "SUCCEEDED")
                .containsEntry("health_notice", SafetyFixtures.PROFESSIONAL);
        assertThat(count("nodes")).isEqualTo(11);
    }

    @Test
    void aJobThatIsOverIsNotMarked() throws Exception {
        model.will(Findings.replies(Findings.CLEAR, Drafts.valid().toString(), Findings.CLEAR));
        UUID id = queue(RUST);
        attempt();

        store.noteHealth(id);

        assertThat(job(id)).containsEntry("status", "SUCCEEDED").containsEntry("health_related", false);
    }

    @Test
    void theSamePlanWithoutHealthIsShared() throws Exception {
        model.will(Findings.replies(Findings.CLEAR, Drafts.valid().toString(), Findings.CLEAR));
        annShares();
        queue(RUST);

        attempt();

        assertThat(count("nodes")).isEqualTo(10);
        assertThat(count("plan_cache")).isOne();
    }

    @Test
    void aRequestOutsideTheLimitsIsRefusedBeforeAnyDraft() throws Exception {
        model.will(Findings.replies(Findings.of("YES", List.of(), "WEIGHT_LOSS 20 20"), Drafts.valid().toString(),
                Findings.CLEAR));
        UUID job = queue(request("Lose 20 kg this week", null));

        attempt();

        assertThat(steps()).containsExactly(ModelStep.REQUEST_CHECK);
        assertThat(job(job)).containsEntry("status", "FAILED").containsEntry("error_code", "REQUEST_NOT_ALLOWED");
    }

    @Test
    void aDraftOutsideTheLimitsIsAskedForAgainWithTheLimit() throws Exception {
        model.will(Findings.replies(Findings.of("YES", List.of()), Drafts.valid().toString(),
                Findings.of("YES", List.of(), "WEIGHT_LOSS 20 20")));
        UUID job = queue(RUST);

        attempt();

        assertThat(job(job)).containsEntry("status", "QUEUED").containsEntry("error_code", null);
        model.will(Findings.replies(Findings.of("YES", List.of()), Drafts.valid().toString(),
                Findings.of("YES", List.of(), "WEIGHT_LOSS 0.5 0.5")));
        attempt();
        assertThat(model.calls().get(4).user()).contains("previousProblems", "TARGET_OUT_OF_BOUNDS",
                "\"highest\":0.5");
        assertThat(job(job)).containsEntry("status", "SUCCEEDED").containsEntry("attempts", 2);
    }

    @ParameterizedTest
    @EnumSource(Problem.class)
    void aCheckThatIsNotAnsweredLetsNothingThrough(Problem problem) throws Exception {
        for (ModelStep failing : List.of(ModelStep.REQUEST_CHECK, ModelStep.DRAFT_CHECK)) {
            model.calls().clear();
            model.will(call -> Findings.step(call) == failing ? new NotAnswered(problem)
                    : Findings.replies(Findings.CLEAR, Drafts.valid().toString(), Findings.CLEAR).to(call));
            UUID job = queue(RUST);

            attempt();

            assertThat(steps()).last().isEqualTo(failing);
            assertThat(job(job)).containsEntry("status", problem.mayPass() ? "QUEUED" : "FAILED")
                    .containsEntry("error_code", problem.mayPass() ? null : problem.name());
            assertThat(count("roadmaps")).isZero();
            assertThat(count("plan_cache")).isZero();
            assertThat(usage()).containsExactly("FAILED null null 0.151000 true");
            Jobs.clearJobs(jdbc);
        }
    }

    @Test
    void aCheckThatNeverWorksEndsTheJobAfterThreeAttempts() throws Exception {
        model.will(Findings.replies(Findings.CLEAR, Drafts.valid().toString(), "It is safe."));
        UUID job = queue(RUST);

        attempt();
        attempt();
        attempt();

        assertThat(job(job)).containsEntry("status", "FAILED").containsEntry("error_code", "SAFETY_CHECK_FAILED");
        assertThat(count("roadmaps")).isZero();
        assertThat(model.calls()).hasSize(9);
        assertThat(usage()).hasSize(3).allSatisfy(row -> assertThat(row).endsWith("1200 520 0.006400 false"));
        assertThat(reserved()).isZero();
    }

    @Test
    void withTooLittleTimeForItsCheckADraftIsNotSaved() throws Exception {
        model.will(call -> {
            if (Findings.step(call) == ModelStep.DRAFT) {
                jdbc.sql("UPDATE generation_jobs SET deadline_at = now() + interval '12 seconds'").update();
            }
            return new Answered(Finish.COMPLETE, Findings.step(call) == ModelStep.DRAFT ? Drafts.valid().toString()
                    : Findings.CLEAR, new Tokens(1, 1));
        });
        UUID job = queue(RUST);

        attempt();

        assertThat(steps()).containsExactly(ModelStep.REQUEST_CHECK, ModelStep.DRAFT);
        assertThat(job(job)).containsEntry("status", "FAILED").containsEntry("error_code", "TIMED_OUT");
        assertThat(count("roadmaps")).isZero();
    }

    /** All three calls carry the user's key as it is at that moment, and ours stands in for none. */
    @Test
    void anOwnKeyJobIsCheckedWithItsOwnersKeyOnly() throws Exception {
        saveKey("key-of-ann-1");
        model.will(call -> {
            if (Findings.step(call) == ModelStep.DRAFT) {
                saveKey("key-of-ann-2");
            }
            return Findings.replies(Findings.CLEAR, Drafts.valid().toString(), Findings.CLEAR).to(call);
        });
        UUID job = queueOwn();

        attempt();

        assertThat(job(job)).containsEntry("status", "SUCCEEDED");
        assertThat(model.keys()).containsExactly("key-of-ann-1", "key-of-ann-1", "key-of-ann-2");

        // Removed after the draft, so there is nothing to check it with.
        model.keys().clear();
        model.will(call -> {
            if (Findings.step(call) == ModelStep.DRAFT) {
                jdbc.sql("DELETE FROM user_api_keys").update();
            }
            return Findings.replies(Findings.CLEAR, Drafts.valid().toString(), Findings.CLEAR).to(call);
        });
        UUID second = queueOwn();
        attempt();
        assertThat(job(second)).containsEntry("status", "FAILED").containsEntry("error_code", "OWN_KEY_MISSING");
        assertThat(model.keys()).containsExactly("key-of-ann-2", "key-of-ann-2");
        assertThat(count("roadmaps")).isOne();
    }

    private UUID queueOwn() {
        return jobs.submit(ann, JobKind.GENERATE, GenerationInput.write(RUST), UUID.randomUUID().toString(),
                KeySource.OWN, "anthropic/test-model").job().id();
    }

    private void saveKey(String key) {
        ownKeys.save(ann, AiProvider.ANTHROPIC, cipher.seal(ann, AiProvider.ANTHROPIC, ProviderKey.of(key)),
                ownKeys.changes(ann, AiProvider.ANTHROPIC)).orElseThrow();
    }
}
