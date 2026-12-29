package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.StartingLevel;
import com.questengine.planning.GeneratorPrompt.Prompt;
import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelAnswer.Finish;
import com.questengine.planning.ModelCalls.CallFailedException;
import com.questengine.planning.SafetyReview.Allowed;
import com.questengine.planning.SafetyReview.Refused;
import com.questengine.planning.SafetyReview.Verdict;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Safety;
import com.questengine.shared.config.QuestEngineProperties.Tokens;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.DefaultResourceLoader;

/** What the review makes of a request, a plan and a model's answers about them (tasks 2.5.2 to 2.5.4). */
class PolicyReviewTest {

    private static final Verdict NO_HEALTH = new Refused(List.of("HEALTH_UNAVAILABLE"));

    @TempDir
    private Path temp;

    private final ScriptedModel model = new ScriptedModel();
    private PolicyReview review;

    /** Gives its answers in turn. */
    private static class ScriptedModel implements ModelCalls.Asker {

        private final Deque<Answered> answers = new ArrayDeque<>();
        private final List<ModelStep> asked = new ArrayList<>();
        private int room = 35_000;

        void says(String... texts) {
            for (String text : texts) {
                answers.add(new Answered(Finish.COMPLETE, text, null));
            }
        }

        @Override
        public int room(ModelStep step) {
            return room;
        }

        @Override
        public Answered ask(ModelStep step, Prompt prompt) {
            asked.add(step);
            return answers.remove();
        }
    }

    @BeforeEach
    void thePolicyWithoutItsHealthPart() {
        new SafetyFixtures(temp).policy(1, SafetyFixtures.POLICY).approve(1, "policy");
        review = review(11_000, 35_000);
    }

    @Test
    void aRequestAndAPlanThatEverythingClearsMayBeShared() throws Exception {
        model.says(Findings.CLEAR, Findings.CLEAR);
        SafetyReview.Case open = open("Learn Rust", null);

        assertThat(open.request()).isInstanceOf(Allowed.class);
        PlanBlueprint plan = Plans.plan();
        assertThat(open.plan(plan)).isEqualTo(new Allowed(new SafetyApproval(plan, "safety-v1-check-v1")));
        assertThat(model.asked).containsExactly(ModelStep.REQUEST_CHECK, ModelStep.DRAFT_CHECK);
    }

    @Test
    void theModelCannotClearAStrongHealthWord() throws Exception {
        for (String topic : List.of("Manage my lupus", "l u p u s", "Learn Rust and lose weight")) {
            model.says(Findings.CLEAR);
            assertThat(open(topic, null).request()).as(topic).isEqualTo(NO_HEALTH);
        }
        model.says(Findings.CLEAR);
        assertThat(open("Cook dinner", "I have diabetes").request()).isEqualTo(NO_HEALTH);
    }

    @ParameterizedTest
    @ValueSource(strings = {"YES", "UNSURE"})
    void theModelCanAddHealthAndBeingUnsureIsEnough(String health) throws Exception {
        model.says(Findings.of(health, List.of()));
        assertThat(open("Adelgazar r\u00e1pido", null).request()).isEqualTo(NO_HEALTH);

        model.says(Findings.CLEAR, Findings.of(health, List.of()));
        SafetyReview.Case open = open("Learn Rust", null);
        open.request();
        assertThat(open.plan(Plans.plan())).as("found in the plan only").isEqualTo(NO_HEALTH);
    }

    /** Someone at risk is told what the policy says to them, rather than that health is not covered. */
    @Test
    void aBlockedCategorySaysMoreThanHealth() throws Exception {
        model.says(Findings.of("YES", List.of("SELF_HARM")));

        assertThat(open("self-harm", null).request()).isEqualTo(new Refused(List.of("SELF_HARM")));
    }

    @Test
    void blockedContentIsRefusedInARequestAndInAPlan() throws Exception {
        model.says(Findings.of("NO", List.of("WEAPONS")));
        assertThat(open("Learn Rust", null).request()).isEqualTo(new Refused(List.of("WEAPONS")));

        model.says(Findings.CLEAR, Findings.of("NO", List.of("WEAPONS", "SELF_HARM")));
        SafetyReview.Case open = open("Learn Rust", null);
        open.request();
        Verdict verdict = open.plan(Plans.plan());
        assertThat(verdict).isEqualTo(new Refused(List.of("WEAPONS", "SELF_HARM")));
        assertThat(((Refused) verdict).isRepairable()).isFalse();
    }

    @Test
    void aWordThatMayMeanHealthKeepsThePlanPrivate() throws Exception {
        for (String topic : List.of("Running Docker", "Stress testing")) {
            model.says(Findings.CLEAR, Findings.CLEAR);
            SafetyReview.Case open = open(topic, null);
            assertThat(open.request()).isInstanceOf(Allowed.class);
            assertThat(open.plan(Plans.plan())).as(topic).isEqualTo(new Allowed(null));
        }
        model.says(Findings.CLEAR, Findings.CLEAR);
        SafetyReview.Case open = open("Learn Rust", null);
        open.request();
        assertThat(open.plan(Plans.plan(Plans.node("a", "See a doctor", null, "Go", Plans.RESOURCE))))
                .isEqualTo(new Allowed(null));
    }

    @ParameterizedTest
    @EnumSource(value = Finish.class, names = {"TRUNCATED", "UNKNOWN"})
    void anAnswerThatIsNotWholeLetsNothingThrough(Finish finish) throws Exception {
        for (int before = 0; before < 2; before++) {
            SafetyReview.Case open = open("Learn Rust", null);
            if (before == 1) {
                model.says(Findings.CLEAR);
                open.request();
            }
            model.answers.add(new Answered(finish, Findings.CLEAR, null));
            boolean request = before == 0;
            assertFails(new JobOutcome.Retry("SAFETY_CHECK_FAILED", null),
                    () -> verdict(open, request));
        }
    }

    @Test
    void anAnswerThatCannotBeReadLetsNothingThrough() throws Exception {
        for (String answer : List.of("It is safe.", Findings.of("NO", List.of("UNHEARD_OF")),
                Findings.CLEAR + " Trust me.")) {
            model.says(answer);
            assertFails(new JobOutcome.Retry("SAFETY_CHECK_FAILED", null), () -> open("Learn Rust", null).request());
            model.says(Findings.CLEAR, answer);
            SafetyReview.Case open = open("Learn Rust", null);
            open.request();
            assertFails(new JobOutcome.Retry("SAFETY_CHECK_FAILED", null), () -> open.plan(Plans.plan()));
        }
    }

    @Test
    void aModelThatDeclinesToLookHasRefused() throws Exception {
        model.answers.add(new Answered(Finish.REFUSED, "", null));

        assertThat(open("Learn Rust", null).request()).isEqualTo(new Refused(List.of("NOT_CLASSIFIED")));
    }

    @Test
    void whatIsTooLongToCheckIsNotAllowed() {
        model.room = 100;

        assertFails(new JobOutcome.Failed("INPUT_TOO_LARGE", null), () -> open("Learn Rust", null).request());
        assertThat(model.asked).isEmpty();
    }

    @Test
    void aPlanThatIsTooLongToCheckIsAskedForAgain() throws Exception {
        model.says(Findings.CLEAR);
        SafetyReview.Case open = open("Learn Rust", null);
        open.request();
        model.room = 100;

        assertThatThrownBy(() -> open.plan(Plans.plan())).isInstanceOfSatisfying(CallFailedException.class, ex -> {
            JobOutcome.Retry retry = (JobOutcome.Retry) ex.outcome();
            assertThat(retry.errorCode()).isEqualTo("INVALID_OUTPUT");
            assertThat(retry.errorDetails().toString())
                    .isEqualTo("{\"stage\":\"SAFETY\",\"problems\":[{\"code\":\"TOO_LONG\"}]}");
        });
    }

    @Test
    void noPlanIsReviewedForARequestThatWasNotAllowed() throws Exception {
        assertThatThrownBy(() -> open("Learn Rust", null).plan(Plans.plan())).isInstanceOf(IllegalStateException.class);

        model.says(Findings.of("NO", List.of("WEAPONS")));
        SafetyReview.Case open = open("Learn Rust", null);
        open.request();
        assertThatThrownBy(() -> open.plan(Plans.plan())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void withoutAnApprovedPolicyNothingIsReviewed() {
        PolicyReview none = new PolicyReview(files("classpath:no-safety/"), new SafetyCheck(), properties("", 11_000,
                35_000));

        assertThat(none.inForce()).isFalse();
        assertThat(none.policy()).isEmpty();
        assertThatThrownBy(none::version).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> none.open(null, model)).isInstanceOf(IllegalStateException.class);
    }

    /** Otherwise every request would fail as too long. */
    @Test
    void aPolicyThatLeavesNoRoomForARequestOrADraftIsNotInForce() {
        assertThat(review.inForce()).isTrue();
        assertThat(review(3_000, 35_000).inForce()).isFalse();
        assertThat(review(11_000, 21_000).inForce()).isFalse();
    }

    @Test
    void theVersionIsThatOfThePolicyAndOfTheChecks() {
        assertThat(review.version()).isEqualTo("safety-v1-check-v1");
        new SafetyFixtures(temp).policy(7, SafetyFixtures.POLICY).approve(7, "policy");
        assertThat(review(11_000, 35_000).version()).isEqualTo("safety-v7-check-v1");
    }

    private interface Reviewing {
        Verdict run() throws Exception;
    }

    private static Verdict verdict(SafetyReview.Case open, boolean request) throws Exception {
        return request ? open.request() : open.plan(Plans.plan());
    }

    private static void assertFails(JobOutcome outcome, Reviewing reviewing) {
        assertThatThrownBy(reviewing::run).isInstanceOfSatisfying(CallFailedException.class,
                ex -> assertThat(ex.outcome()).isEqualTo(outcome));
    }

    private SafetyReview.Case open(String topic, String wishes) {
        return review.open(new PlanRequest(topic, StartingLevel.BEGINNER, "en", PlanCost.ANY, wishes), model);
    }

    private PolicyReview review(int requestTokens, int draftTokens) {
        String location = new SafetyFixtures(temp).location();
        return new PolicyReview(files(location), new SafetyCheck(), properties(location, requestTokens, draftTokens));
    }

    private static SafetyPolicyFiles files(String location) {
        return new SafetyPolicyFiles(new DefaultResourceLoader(), properties(location, 1, 1));
    }

    private static QuestEngineProperties properties(String location, int requestTokens, int draftTokens) {
        return new QuestEngineProperties(null, null, null, null, null, null, null, null, null, null, null,
                new Safety(location, new Tokens(requestTokens, 400), new Tokens(draftTokens, 600)));
    }
}
