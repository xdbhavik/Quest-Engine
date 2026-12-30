package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.RealPlanRules;
import com.questengine.blueprint.StartingLevel;
import com.questengine.planning.PlanChecks.Passed;
import com.questengine.planning.PlanChecks.Rejected;
import com.questengine.planning.PlanChecks.Result;
import com.questengine.planning.PlanChecks.Stage;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Generation;
import com.questengine.shared.config.QuestEngineProperties.Graph;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Each check on its own and their order (tasks 2.4.3 and 2.4.6). */
class PlanChecksTest {

    private static final PlanRequest ANYTHING =
            new PlanRequest("Learn chess", StartingLevel.BEGINNER, null, PlanCost.ANY, null);
    private static final String MARKER = "marker-4c1f";

    /** The plan that the safety review was last asked about. */
    private final AtomicReference<PlanBlueprint> reviewed = new AtomicReference<>();
    private final PlanChecks checks = checks(10, 30);

    @Test
    void aGoodDraftPassesWithTheApprovalOfExactlyThatPlan() throws Exception {
        Passed passed = (Passed) check(Drafts.valid());

        assertThat(passed.plan().nodes()).hasSize(10);
        assertThat(passed.plan().edges()).hasSize(9);
        assertThat(passed.approval().plan()).isSameAs(passed.plan());
        assertThat(passed.toString()).doesNotContain("Step");
    }

    @Test
    void whatIsReviewedAndKeptIsTheCleanedText() throws Exception {
        ObjectNode draft = Drafts.valid();
        Drafts.node(draft, 0).put("title", "  A\u202Etitle\u0000 ").put("description", " ");

        Passed passed = (Passed) check(draft);

        assertThat(passed.plan().nodes().getFirst().title()).isEqualTo("Atitle");
        assertThat(passed.plan().nodes().getFirst().description()).isNull();
        assertThat(reviewed.get()).isEqualTo(passed.plan());
    }

    @Test
    void aFenceUnknownFieldsAndAnotherCaseDoNoHarm() throws Exception {
        ObjectNode draft = Drafts.valid();
        draft.put("thoughts", "none");
        Drafts.node(draft, 0).put("xpValue", 9000).put("id", "x");
        Drafts.resource(draft, 0).put("kind", "doc").put("cost", "Free");

        assertThat(check("```json\n" + draft + "\n```")).isEqualTo(check(draft)).isInstanceOf(Passed.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"```json", "```JSON  \r", "```"})
    void aFenceIsTakenOffHoweverItIsWritten(String opening) throws Exception {
        assertThat(check(" \n" + opening + "\n" + Drafts.valid() + "```\n")).isInstanceOf(Passed.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"```", "``````", "```\n```", "```json```", "```json\n", "```python\n{}\n```"})
    void aFenceWithoutAPlanInItIsNoPlan(String text) throws Exception {
        rejected(Stage.SCHEMA, check(text));
    }

    /** A worker that is kept busy here cannot be interrupted, so two such answers would stop all generation. */
    @Test
    void thousandsOfEmptyLinesAreReadAtOnce() throws Exception {
        String lines = "\n".repeat(100_000);
        String spaces = " \n".repeat(100_000);
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            for (String text : List.of("```json" + lines, "```" + lines + "x", "```json" + spaces + "{}" + spaces,
                    lines, "```json" + lines + "```" + lines + "x")) {
                rejected(Stage.SCHEMA, check(text));
            }
            assertThat(check("```json" + lines + Drafts.valid() + lines + "```")).isInstanceOf(Passed.class);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Here is your plan: {}", "{\"nodes\": [", "{} {}", "{\"nodes\":[],\"edges\":[]} done"})
    void whatIsNotOneJsonObjectIsNoPlan(String text) throws Exception {
        assertThat(rejected(Stage.SCHEMA, check(text)).toString()).doesNotContain("plan:", "done");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "null | {code:'NOT_A_PLAN'}",
            "{} | {code:'MISSING',at:['nodes']}, {code:'MISSING',at:['edges']}",
            "[] | {code:'WRONG_TYPE'}",
            "{nodes:[null],edges:[]} | {code:'MISSING',at:['nodes[0]']}",
            "{nodes:3,edges:[]} | {code:'WRONG_TYPE',at:['nodes']}",
            "{nodes:[{tier:'marker'}],edges:[]} | {code:'WRONG_TYPE',at:['nodes[0].tier']}",
            "{nodes:[],edges:[{from:'a'}]} | {code:'MISSING',at:['edges[0]']}"})
    void aPlanOfTheWrongShapeIsRefusedWithThePlace(String draft, String problems) throws Exception {
        assertThat(rejected(Stage.SCHEMA, check(json(draft).toString())).get("problems")).isEqualTo(list(problems));
    }

    @Test
    void jsonThatBreaksOffInsideIsNotTakenForAWrongType() throws Exception {
        for (String broken : List.of("{\"nodes\":[{\"key\":\"a\",,}],\"edges\":[]}", "{\"nodes\":[{\"key\":\"a\"")) {
            assertThat(rejected(Stage.SCHEMA, check(broken)).get("problems"))
                    .isEqualTo(list("{code:'NOT_JSON',at:['nodes[0]']}"));
        }
    }

    @Test
    void missingPartsOfANodeAreNamed() throws Exception {
        ObjectNode draft = Drafts.valid();
        Drafts.node(draft, 2).remove(List.of("key", "checklist"));
        Drafts.node(draft, 3).withArray("resources").addNull();
        assertProblems(Stage.SCHEMA, draft, "{code:'MISSING',at:['nodes[2].checklist']},"
                + "{code:'MISSING',at:['nodes[2].key']}, {code:'MISSING',at:['nodes[3].resources[1]']}");

        for (String number : List.of("tier", "estimatedMinutes", "requiredGoal")) {
            ObjectNode without = Drafts.valid();
            Drafts.node(without, 1).remove(number);
            rejected(Stage.SCHEMA, check(without));
        }
        ObjectNode unlisted = Drafts.valid();
        Drafts.resource(unlisted, 1).put("kind", MARKER);
        assertProblems(Stage.SCHEMA, unlisted, "{code:'WRONG_TYPE',at:['nodes[1].resources[0].kind']}");
    }

    @Test
    void theFieldRulesOfAUsersOwnSaveApplyAndNoTextIsRepeated() throws Exception {
        ObjectNode draft = Drafts.valid();
        Drafts.node(draft, 0).put("title", MARKER.repeat(20)).put("tier", 21);
        Drafts.node(draft, 1).put("title", " ");
        Drafts.item(draft, 2).put("estimatedMinutes", 0);
        Drafts.resource(draft, 3).put("title", MARKER.repeat(20));

        assertProblems(Stage.SCHEMA, draft, "{code:'TOO_LARGE',at:['nodes[0].tier'],limit:20},"
                + "{code:'TOO_LONG',at:['nodes[0].title'],limit:120}, {code:'MISSING',at:['nodes[1].title']},"
                + "{code:'TOO_SMALL',at:['nodes[2].checklist[0].estimatedMinutes'],limit:1},"
                + "{code:'TOO_LONG',at:['nodes[3].resources[0].title'],limit:120}");
    }

    @Test
    void aLinkToAnotherSiteIsDroppedBeforeItsMistakesCount() throws Exception {
        ObjectNode draft = Drafts.valid();
        Drafts.resource(draft, 0).put("url", "https://example.com/").put("title", "").put("language", "?");

        Passed passed = (Passed) check(draft);

        assertThat(passed.plan().nodes().get(0).resources()).isEmpty();
        assertThat(passed.plan().nodes().get(1).resources()).hasSize(1);
        assertThat(passed.approval().plan()).isEqualTo(passed.plan());
    }

    @Test
    void theGraphGatesNamePlacesInsteadOfTheModelsKeys() throws Exception {
        ObjectNode cycle = Drafts.valid();
        Drafts.edge(cycle, "step-3", "step-2");
        assertProblems(Stage.GRAPH, cycle, "{code:'CYCLE',at:['nodes[2]','nodes[3]']}");

        ObjectNode edges = Drafts.valid();
        Drafts.edge(edges, "step-0", "step-1");
        Drafts.edge(edges, MARKER, "step-9");
        assertProblems(Stage.GRAPH, edges, "{code:'MISSING_ENDPOINT',at:['edges[10]']},"
                + "{code:'DUPLICATE_EDGE',at:['edges[0]','edges[9]']}");

        ObjectNode self = Drafts.valid();
        Drafts.edge(self, "step-4", "step-4");
        assertThat(rejected(Stage.GRAPH, check(self)).toString()).contains("SELF_EDGE", "edges[9]");

        ObjectNode same = Drafts.valid();
        Drafts.node(same, 4).put("key", "step-5");
        assertThat(rejected(Stage.GRAPH, check(same)).toString())
                .contains("DUPLICATE_NODE_KEY", "nodes[4]", "nodes[5]");

        ObjectNode noGoal = Drafts.valid();
        Drafts.node(noGoal, 9).put("requiredGoal", false);
        assertProblems(Stage.GRAPH, noGoal, "{code:'NO_TERMINAL_GOAL',at:['nodes[9]']}");
    }

    @Test
    void aPlanMustBeAPlausibleSize() throws Exception {
        assertProblems(Stage.FEASIBILITY, Drafts.valid(9), "{code:'TOO_FEW_NODES',limit:10}");
        assertProblems(Stage.FEASIBILITY, Drafts.valid(31), "{code:'TOO_MANY_NODES',limit:30}");
        assertThat(check(Drafts.valid(30))).isInstanceOf(Passed.class);
        rejected(Stage.GRAPH, check(Drafts.valid(41)));
    }

    @Test
    void estimatesChecklistsAndTitlesMustBePlausible() throws Exception {
        ObjectNode draft = Drafts.valid();
        Drafts.node(draft, 0).put("estimatedMinutes", 9).putArray("checklist");
        Drafts.node(draft, 1).put("estimatedMinutes", 601);
        Drafts.item(draft, 2).put("estimatedMinutes", 61);
        Drafts.node(draft, 5).put("title", " STEP:  4! ");

        assertProblems(Stage.FEASIBILITY, draft, "{code:'TOO_SMALL',at:['nodes[0].estimatedMinutes'],limit:10},"
                + "{code:'EMPTY',at:['nodes[0].checklist']},"
                + "{code:'TOO_LARGE',at:['nodes[1].estimatedMinutes'],limit:600},"
                + "{code:'MORE_MINUTES_THAN_ITS_NODE',at:['nodes[2].checklist'],limit:60},"
                + "{code:'DUPLICATE_TITLE',at:['nodes[4]','nodes[5]']}");
    }

    @Test
    void namesThatDifferOnlyInASignAreNotTheSame() throws Exception {
        ObjectNode draft = Drafts.valid();
        List<String> names = List.of("C", "C++", "C#", "\u043a", "\u5b57", "?!", "...");
        for (int i = 0; i < names.size(); i++) {
            Drafts.node(draft, i).put("title", names.get(i));
        }
        assertThat(check(draft)).isInstanceOf(Passed.class);
    }

    @Test
    void resourcesMustBeFreeAndInTheLanguageThatWasAskedFor() throws Exception {
        ObjectNode draft = Drafts.valid();
        Drafts.resource(draft, 0).put("cost", "PAID");
        Drafts.resource(draft, 1).put("language", "de");
        Drafts.resource(draft, 2).put("language", "en-US");
        PlanRequest strict = new PlanRequest("Learn chess", StartingLevel.BEGINNER, "en-GB", PlanCost.FREE_ONLY, null);

        assertThat(rejected(Stage.RESOURCES, checks.check(draft.toString(), strict, allowing())).get("problems"))
                .isEqualTo(list("{code:'NOT_FREE',at:['nodes[0].resources[0].cost']},"
                        + "{code:'OTHER_LANGUAGE',at:['nodes[1].resources[0].language']}"));
        assertThat(check(draft)).isInstanceOf(Passed.class);

        Drafts.resource(draft, 3).put("language", MARKER + ".");
        assertProblems(Stage.RESOURCES, draft, "{code:'NOT_A_LANGUAGE',at:['nodes[3].resources[0].language']}");
    }

    @Test
    void theSafetyReviewComesLastAndDecides() throws Exception {
        Result result = checks.check(Drafts.valid().toString(), ANYTHING,
                review(plan -> { }, new SafetyReview.Refused(List.of("SELF_HARM"))));

        assertThat(rejected(Stage.SAFETY, result).get("problems")).isEqualTo(list("{code:'SELF_HARM'}"));
        assertThat(((Rejected) result).mayImprove()).as("blocked content is not asked for again").isFalse();
        assertThatThrownBy(() -> new SafetyReview.Refused(List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SafetyReview.Refused(List.of("You said: " + MARKER)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining(MARKER);
    }

    /** Every kind of mistake at once, put right one after another. */
    @Test
    void theFirstKindThatFailsIsTheOnlyOneReported() throws Exception {
        ObjectNode draft = Drafts.valid();
        Drafts.node(draft, 0).put("title", "");
        ObjectNode back = Drafts.edge(draft, "step-3", "step-2");
        Drafts.node(draft, 1).put("estimatedMinutes", 9999);
        Drafts.resource(draft, 2).put("cost", "PAID");
        PlanRequest free = new PlanRequest("Learn chess", StartingLevel.BEGINNER, null, PlanCost.FREE_ONLY, null);
        SafetyReview.Case refusing = review(reviewed::set, new SafetyReview.Refused(List.of("NO")));

        rejected(Stage.SCHEMA, checks.check(draft.toString(), free, refusing));
        Drafts.node(draft, 0).put("title", "Begin");
        rejected(Stage.GRAPH, checks.check(draft.toString(), free, refusing));
        back.put("from", "step-0").put("to", "step-2");
        rejected(Stage.FEASIBILITY, checks.check(draft.toString(), free, refusing));
        Drafts.node(draft, 1).put("estimatedMinutes", 99);
        rejected(Stage.RESOURCES, checks.check(draft.toString(), free, refusing));
        assertThat(reviewed.get()).as("not reviewed before all else is right").isNull();
        Drafts.resource(draft, 2).put("cost", "FREE");
        rejected(Stage.SAFETY, checks.check(draft.toString(), free, refusing));
    }

    @Test
    void aHopelessDraftMakesAShortReport() throws Exception {
        ObjectNode draft = Drafts.valid(50);
        for (int i = 0; i < 1000; i++) {
            Drafts.edge(draft, "nowhere-" + i, "step-1");
        }
        assertThat(rejected(Stage.GRAPH, checks.check(draft.toString(), ANYTHING, allowing()))
                .toString().length()).isLessThan(5000);
        assertThat(rejected(Stage.SCHEMA, check("[".repeat(PlanReader.MAX_TEXT + 1))).toString())
                .contains("TOO_LONG");
        rejected(Stage.SCHEMA, check("[".repeat(100_000)));
    }

    @Test
    void aHealthPlanBeginsWithTheDisclaimerWhateverItsShape() throws Exception {
        SafetyPolicy.Health health = SafetyFixtures.policy().health();
        SafetyReview.Case aboutHealth = review(reviewed::set, new SafetyReview.Allowed(null, health));
        // Three steps that nothing comes before, one of which took the name of ours.
        ObjectNode draft = Drafts.valid();
        draft.withArray("edges").remove(1);
        draft.withArray("edges").remove(0);
        Drafts.edge(draft, "disclaimer", "step-9");
        Drafts.edge(draft, "step-1", "step-9");
        Drafts.node(draft, 0).put("key", "disclaimer");

        Passed passed = (Passed) checks.check(draft.toString(), ANYTHING, aboutHealth);

        PlanBlueprint.PlanNode first = passed.plan().nodes().getFirst();
        assertThat(first.key()).isEqualTo("disclaimer-2");
        assertThat(first.title()).isEqualTo(SafetyFixtures.DISCLAIMER);
        assertThat(first.description()).isEqualTo("TEST ONLY: disclaimer text.");
        assertThat(first.checklist()).extracting(PlanBlueprint.PlanItem::label).containsExactly("TEST ONLY: read");
        assertThat(first.requiredGoal()).isFalse();
        assertThat(passed.plan().nodes()).hasSize(11).endsWith(reviewed.get().nodes().getLast());
        assertThat(passed.plan().edges()).filteredOn(edge -> edge.from().equals("disclaimer-2"))
                .extracting(PlanBlueprint.PlanEdge::to).containsExactly("disclaimer", "step-1", "step-2");
        assertThat(passed.isAboutHealth()).isTrue();
        assertThat(passed.approval()).isNull();
        assertThat(reviewed.get().nodes()).as("the model's own text is what is reviewed").hasSize(10);
    }

    @Test
    void noHealthPlanWithoutItsDisclaimerCanEvenBeMade() throws Exception {
        PlanBlueprint plan = ((Passed) check(Drafts.valid())).plan();
        SafetyPolicy.Health health = SafetyFixtures.policy().health();
        SafetyPolicy.Disclaimer disclaimer = health.disclaimer();
        PlanBlueprint right = DisclaimerStep.before(plan, disclaimer);
        List<PlanBlueprint> wrong = List.of(plan,
                new PlanBlueprint(right.nodes(), right.edges().subList(1, right.edges().size())),
                DisclaimerStep.before(plan, new SafetyPolicy.Disclaimer("Other", disclaimer.text(), "x")),
                DisclaimerStep.before(right, new SafetyPolicy.Disclaimer("Before", "x", "x")));

        assertThat(new Passed(right, null, health).isAboutHealth()).isTrue();
        for (PlanBlueprint each : wrong) {
            assertThatThrownBy(() -> new Passed(each, null, health)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new Passed(right, new SafetyApproval(right, "s"), health))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SafetyReview.Allowed(new SafetyApproval(plan, "s"),
                SafetyFixtures.policy().health())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aTargetOutsideItsLimitsMayImproveAndTheLimitsAreTold() throws Exception {
        Rejected rejected = (Rejected) checks.check(Drafts.valid().toString(), ANYTHING, review(plan -> { },
                new SafetyReview.Refused(List.of("TARGET_OUT_OF_BOUNDS", "TARGET_WITHOUT_LIMIT"),
                        List.of(SafetyFixtures.policy().health().measures().getFirst()))));

        assertThat(rejected.mayImprove()).isTrue();
        // As texts, because the numbers are not of the same class.
        assertThat(rejected.details().get("problems").toString()).isEqualTo(list("{code:'TARGET_OUT_OF_BOUNDS',limits:["
                + "{measure:'WEIGHT_LOSS',meaning:'TEST ONLY: weight lost',unit:'kg a week',lowest:0,highest:0.5}]},"
                + "{code:'TARGET_WITHOUT_LIMIT'}").toString());
    }

    @Test
    void otherLimitsAreAnotherVersion() throws Exception {
        assertThat(checks.version()).startsWith("checks-v1-").isEqualTo(checks(10, 30).version())
                .isNotEqualTo(checks(10, 29).version());
        assertThat(new PlanVersions("a/b", GeneratorPrompt.VERSION, checks.version(), "s").validation())
                .isEqualTo(checks.version());
    }

    private Result check(ObjectNode draft) throws Exception {
        return check(draft.toString());
    }

    private Result check(String draft) throws Exception {
        return checks.check(draft, ANYTHING, allowing());
    }

    private void assertProblems(Stage stage, ObjectNode draft, String problems) throws Exception {
        assertThat(rejected(stage, check(draft)).get("problems")).isEqualTo(list(problems));
    }

    private static JsonNode rejected(Stage stage, Result result) {
        assertThat(result).isInstanceOf(Rejected.class);
        Rejected rejected = (Rejected) result;
        assertThat(rejected.stage()).as("%s", rejected.details()).isEqualTo(stage);
        assertThat(rejected.details().get("stage").asText()).isEqualTo(stage.name());
        assertThat(rejected.details().toString()).doesNotContain(MARKER);
        return rejected.details();
    }

    private static JsonNode list(String problems) {
        return json("[" + problems + "]");
    }

    /** With names unquoted and texts in single quotes. */
    private static JsonNode json(String text) {
        try {
            return JsonMapper.builder().enable(JsonReadFeature.ALLOW_UNQUOTED_FIELD_NAMES,
                    JsonReadFeature.ALLOW_SINGLE_QUOTES).build().readTree(text);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private SafetyReview.Case allowing() {
        return review(reviewed::set, null);
    }

    /** @param verdict null to approve */
    private static SafetyReview.Case review(Consumer<PlanBlueprint> seen, SafetyReview.Verdict verdict) {
        return new SafetyReview.Case() {
            @Override
            public SafetyReview.Verdict request() {
                throw new AssertionError("The request is not for these checks");
            }

            @Override
            public SafetyReview.Verdict plan(PlanBlueprint plan) {
                seen.accept(plan);
                return verdict == null ? new SafetyReview.Allowed(new SafetyApproval(plan, "safety-test")) : verdict;
            }
        };
    }

    private static PlanChecks checks(int min, int max) {
        QuestEngineProperties properties = new QuestEngineProperties(new Graph(40, 6000), null, null, null,
                null, null, null, null, null, new Generation(min, max, 10, 600, List.of("*.wikipedia.org")), null, null, null);
        return new PlanChecks(properties, RealPlanRules.with(properties));
    }
}
