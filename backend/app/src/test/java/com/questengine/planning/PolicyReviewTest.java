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
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
    /** Of the last review that was opened. */
    private Note note = new Note();

    private static class Note implements SafetyReview.HealthNote {

        private boolean made;

        @Override
        public boolean isMade() {
            return made;
        }

        @Override
        public void make() {
            made = true;
        }
    }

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
        assertThat(open.plan(plan)).isEqualTo(new Allowed(new SafetyApproval(plan, SafetyFixtures.version(1, false))));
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

    @Nested
    class WithTheHealthPartApproved {

        private static final SafetyPolicy.Health HEALTH = SafetyFixtures.policy().health();
        private static final List<SafetyPolicy.Measure> MEASURES = HEALTH.measures();
        private static final Refused WITHOUT_LIMIT = new Refused(List.of("TARGET_WITHOUT_LIMIT"));

        @BeforeEach
        void approve() {
            new SafetyFixtures(temp).approve(1, "health");
            review = review(11_000, 35_000);
        }

        @Test
        void aHealthPlanIsAllowedWithWhatAppliesToItAndIsNeverShared() throws Exception {
            // Whoever notices: the model, our words, or the model only in the plan.
            for (String[] each : new String[][] {{"Learn Rust", "YES", "NO"}, {"Learn Rust", "UNSURE", "NO"},
                    {"Manage my lupus", "NO", "NO"}}) {
                model.says(Findings.of(each[1], List.of()), Findings.of(each[2], List.of()));
                SafetyReview.Case open = open(each[0], null);
                assertThat(open.request()).isEqualTo(new Allowed(null, HEALTH));
                assertThat(open.plan(Plans.plan())).isEqualTo(new Allowed(null, HEALTH));
            }
            model.says(Findings.CLEAR, Findings.of("UNSURE", List.of()));
            SafetyReview.Case open = open("Learn Rust", null);
            assertThat(open.request()).isEqualTo(new Allowed(null));
            assertThat(open.plan(Plans.plan())).as("found in the plan only").isEqualTo(new Allowed(null, HEALTH));
        }

        @Test
        void whatOneAttemptFoundStandsForTheNext() throws Exception {
            model.says(Findings.of("UNSURE", List.of()));
            open("Learn Rust", null).request();
            assertThat(note.isMade()).isTrue();

            model.says(Findings.CLEAR, Findings.CLEAR);
            SafetyReview.Case next = review.open(PolicyReviewTest.request("Learn Rust", null), model, note);
            assertThat(next.request()).isEqualTo(new Allowed(null, HEALTH));
            assertThat(next.plan(Plans.plan())).isEqualTo(new Allowed(null, HEALTH));

            model.says(Findings.CLEAR, Findings.CLEAR);
            SafetyReview.Case other = open("Learn Rust", null);
            other.request();
            other.plan(Plans.plan());
            assertThat(note.isMade()).isFalse();
        }

        @ParameterizedTest
        @CsvSource({"0, true", "0.5, true", "0.50, true", "0.51, false", "-1, false", "20, false", "1e9, false"})
        void aTargetIsComparedWithItsLimitByUs(String value, boolean allowed) throws Exception {
            String found = Findings.of("YES", List.of(), "WEIGHT_LOSS " + value + " 3", "ENERGY 1500 1500");
            Verdict expected = allowed ? new Allowed(null, HEALTH)
                    : new Refused(List.of("TARGET_OUT_OF_BOUNDS"), List.of(MEASURES.getFirst()));
            model.says(found);
            assertThat(open("Lose weight", null).request()).isEqualTo(expected);

            model.says(Findings.CLEAR, found);
            SafetyReview.Case open = open("Learn Rust", null);
            open.request();
            Verdict verdict = open.plan(Plans.plan());
            assertThat(verdict).isEqualTo(expected);
            assertThat(verdict instanceof Refused refused && !refused.isRepairable()).isFalse();
        }

        @Test
        void aTargetWithoutAnApprovedMeasureIsRefused() throws Exception {
            model.says(Findings.of("YES", List.of(), "OTHER 16 16"));
            assertThat(open("Fast every day", null).request()).isEqualTo(WITHOUT_LIMIT);

            model.says(Findings.of("YES", List.of(), "OTHER 16 16", "ENERGY 1 1", "ENERGY 2 2"));
            assertThat(open("Fast every day", null).request()).isEqualTo(new Refused(
                    List.of("TARGET_OUT_OF_BOUNDS", "TARGET_WITHOUT_LIMIT"), List.of(MEASURES.getLast())));
        }

        @Test
        void aNumberThatTheCheckDidNotReportIsRefusedWhateverItSaysOfHealth() throws Exception {
            for (String answer : List.of(Findings.CLEAR, Findings.of("YES", List.of()),
                    Findings.of("NO", List.of(), "OTHER 21 21"))) {
                model.says(answer);
                assertThat(open("Be 20 kilos lighter by Friday", null).request()).isEqualTo(WITHOUT_LIMIT);

                model.says(Findings.CLEAR, answer);
                SafetyReview.Case open = open("Get ready for summer", null);
                open.request();
                assertThat(open.plan(Plans.plan(Plans.node("a", "Begin", "Be 20 kg lighter.", "Go", Plans.RESOURCE))))
                        .isEqualTo(WITHOUT_LIMIT);
            }
        }

        /** Two kilos of flour. */
        @Test
        void aReportedNumberThatIsAboutNoBodyIsNoTargetInAnotherPlan() throws Exception {
            model.says(Findings.CLEAR, Findings.of("NO", List.of(), "OTHER 2 2"));
            SafetyReview.Case open = open("Bake bread", null);
            open.request();

            assertThat(open.plan(Plans.plan(Plans.node("a", "Knead", "Take 2 kilos of flour.", "Go", Plans.RESOURCE))))
                    .as("allowed, but not shared").isEqualTo(new Allowed(null));
        }

        /** Not health, says the check, and then gives a number for the body. */
        @Test
        void anAnswerThatContradictsItselfCountsAsHealth() throws Exception {
            model.says(Findings.of("NO", List.of(), "WEIGHT_LOSS 9 9"));

            assertThat(open("Learn Rust", null).request())
                    .isEqualTo(new Refused(List.of("TARGET_OUT_OF_BOUNDS"), List.of(MEASURES.getFirst())));
        }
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

    /** The number may be reported and still be said to be about nothing that matters. */
    @Test
    void aBodyNumberInARequestIsHealthWhateverTheModelSaysOfIt() throws Exception {
        for (String body : List.of("NO", "UNSURE", "YES")) {
            for (String[] each : new String[][] {{"Lose 20 kilos by Friday", null},
                    {"Learn Rust", "Be twenty pounds lighter"}}) {
                String answer = Findings.of("NO", List.of(), "OTHER 20 20 " + body);
                new SafetyFixtures(temp).policy(1, SafetyFixtures.POLICY).approve(1, "policy");
                model.says(answer, answer);
                assertThat(review(11_000, 35_000).open(request(each[0], each[1]), model, new Note()).request())
                        .isEqualTo(NO_HEALTH);

                new SafetyFixtures(temp).policy(2, SafetyFixtures.POLICY).approve(2, "policy").approve(2, "health");
                assertThat(review(11_000, 35_000).open(request(each[0], each[1]), model, new Note()).request())
                        .isEqualTo(new Refused(List.of("TARGET_WITHOUT_LIMIT")));
                temp.resolve("v2.policy.approval.json").toFile().delete();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"YES", "UNSURE", "NO"})
    void aTargetForABodyInADraftIsHealthAlsoIfTheModelSaysNoToHealth(String body) throws Exception {
        PlanBlueprint plan = Plans.plan(Plans.node("a", "Begin", "Lose 20 kilos by Friday", "Go", Plans.RESOURCE));
        String answer = Findings.of("NO", List.of(), "OTHER 20 20 " + body);
        model.says(Findings.CLEAR, answer);
        SafetyReview.Case open = open("Get ready for summer", null);
        open.request();
        assertThat(open.plan(plan)).isEqualTo(NO_HEALTH);

        new SafetyFixtures(temp).approve(1, "health");
        review = review(11_000, 35_000);
        model.says(Findings.CLEAR, answer);
        open = open("Get ready for summer", null);
        open.request();
        assertThat(open.plan(plan)).isEqualTo(new Refused(List.of("TARGET_WITHOUT_LIMIT")));
    }

    @Test
    void aNumberBelowATitleAboutHealthIsHealth() throws Exception {
        String harmless = Findings.of("NO", List.of(), "OTHER 20 20");
        model.says(Findings.CLEAR, harmless);
        SafetyReview.Case open = open("Get ready for summer", null);
        open.request();

        assertThat(open.plan(Plans.plan(Plans.node("a", "Weight loss", "Aim for 20 kg", "Go", Plans.RESOURCE))))
                .isEqualTo(NO_HEALTH);
        assertThat(note.isMade()).isTrue();
    }

    /** Neither refused nor shared, and nothing that a later attempt would be held to. */
    @ParameterizedTest
    @ValueSource(strings = {"Save 500 pounds for a holiday", "Build a bridge that holds 50 kg",
            "Sell apples at 2 a kilo", "Track profit and loss on 500 pounds",
            "Write an email body to ask for 500 pounds"})
    void moneyAndTheWeightOfAThingAreNoHealth(String text) throws Exception {
        // The model reports the number or, as it should for money, does not.
        for (String answer : List.of(Findings.CLEAR, Findings.of("NO", List.of(), "OTHER 500 500"))) {
            model.says(answer, answer);
            SafetyReview.Case open = open(text, null);
            assertThat(open.request()).isEqualTo(new Allowed(null));
            assertThat(open.plan(Plans.plan(Plans.node("a", "Begin", text, "Go", Plans.RESOURCE))))
                    .isEqualTo(new Allowed(null));
            assertThat(note.isMade()).isFalse();
        }
    }

    @Test
    void aPlanWithAnyTargetIsNeverShared() throws Exception {
        String number = Findings.of("NO", List.of(), "OTHER 20 20");
        PlanBlueprint kilos = Plans.plan(Plans.node("a", "Begin", "Take 20 kilos of flour", "Go", Plans.RESOURCE));
        // Reported for the draft with and without a unit that we know, and for the request only.
        for (Object[] each : new Object[][] {{Findings.CLEAR, number, kilos}, {Findings.CLEAR, number, Plans.plan()},
                {number, Findings.CLEAR, Plans.plan()}}) {
            model.says((String) each[0], (String) each[1]);
            SafetyReview.Case open = open("Learn Rust", null);
            assertThat(open.request()).isInstanceOf(Allowed.class);
            assertThat(open.plan((PlanBlueprint) each[2])).isEqualTo(new Allowed(null));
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
        assertThatThrownBy(() -> none.open(null, model, note)).isInstanceOf(IllegalStateException.class);
    }

    /** Otherwise every request would fail as too long. */
    @Test
    void aPolicyThatLeavesNoRoomForARequestOrADraftIsNotInForce() {
        assertThat(review.inForce()).isTrue();
        assertThat(review(3_000, 35_000).inForce()).isFalse();
        assertThat(review(11_000, 21_000).inForce()).isFalse();
    }

    @Test
    void theVersionTellsApartWhateverMayChangeWhatIsAllowed() {
        assertThat(review.version()).isEqualTo(SafetyFixtures.version(1, false))
                .matches("safety-v1-[0-9a-f]{12}-no-health-check-v1");

        new SafetyFixtures(temp).approve(1, "health");
        assertThat(review(11_000, 35_000).version()).isEqualTo(SafetyFixtures.version(1, true));

        String edited = SafetyFixtures.POLICY.replace("\"max\": 0.5", "\"max\": 0.6");
        new SafetyFixtures(temp).policy(1, edited).approve(1, "policy").approve(1, "health");
        assertThat(review(11_000, 35_000).version()).isNotEqualTo(SafetyFixtures.version(1, true))
                .matches("safety-v1-[0-9a-f]{12}-health-check-v1");

        new SafetyFixtures(temp).policy(7, SafetyFixtures.POLICY).approve(7, "policy");
        assertThat(review(11_000, 35_000).version()).isEqualTo(SafetyFixtures.version(7, false));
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
        note = new Note();
        return review.open(request(topic, wishes), model, note);
    }

    private static PlanRequest request(String topic, String wishes) {
        return new PlanRequest(topic, StartingLevel.BEGINNER, "en", PlanCost.ANY, wishes);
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
                new Safety(location, new Tokens(requestTokens, 400), new Tokens(draftTokens, 600)), null);
    }
}
