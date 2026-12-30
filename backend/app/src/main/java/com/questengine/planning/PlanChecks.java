package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.PlanBlueprint.PlanItem;
import com.questengine.blueprint.PlanBlueprint.PlanNode;
import com.questengine.blueprint.PlanBlueprint.PlanResource;
import com.questengine.blueprint.PlanProblem;
import com.questengine.blueprint.PlanRules;
import com.questengine.blueprint.ResourceCost;
import com.questengine.planning.ModelCalls.CallFailedException;
import com.questengine.planning.SafetyPolicy.Health;
import com.questengine.planning.SafetyPolicy.Measure;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.content.ContentHash;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Decides whether a draft is good enough to be saved (tasks 2.4.3 and 2.4.6; project plan, section 7, step 3). The
 * checks run in the plan's order and stop at the first kind that fails, since the later ones rely on the earlier.
 *
 * <p>Whether the work fits the user's time is not checked, because that is not part of the request (decision 0031).
 */
@Component
class PlanChecks {

    /** Change this with any rule here or in {@link PlanRules}: shared plans are found by it. */
    private static final String VERSION = "checks-v1";

    /** More would only take up the next attempt's input. */
    private static final int MOST_PROBLEMS = 20;
    private static final int MOST_PLACES = 10;

    private static final Pattern LANGUAGE = Pattern.compile("[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8}){0,3}");

    /** The names are stored and told to the model. */
    enum Stage {
        SCHEMA, GRAPH, FEASIBILITY, RESOURCES, SAFETY
    }

    sealed interface Result {
    }

    /**
     * @param plan       what is saved
     * @param approval   null if the plan may not be shared
     * @param health     what applies to the plan if it is about health, or else null. It begins with the disclaimer
     */
    record Passed(PlanBlueprint plan, SafetyApproval approval, Health health) implements Result {

        /** Nothing else is ever saved, so no health plan is without its disclaimer. */
        Passed {
            if (health != null && (approval != null || !DisclaimerStep.comesFirst(plan, health.disclaimer()))) {
                throw new IllegalArgumentException("A plan about health begins with the disclaimer and is not shared");
            }
        }

        boolean isAboutHealth() {
            return health != null;
        }

        /** What it must always be shown with, or null. */
        String healthNotice() {
            return health == null ? null : health.professional();
        }

        @Override
        public String toString() {
            return "Passed[***]";
        }
    }

    /**
     * @param details    the stage, and codes, positions and limits, but nothing that the model or the user wrote
     * @param mayImprove whether another draft may do better
     */
    record Rejected(Stage stage, JsonNode details, boolean mayImprove) implements Result {
    }

    private final QuestEngineProperties.Generation limits;
    private final PlanRules rules;
    private final ResourceHosts hosts;

    PlanChecks(QuestEngineProperties properties, PlanRules rules) {
        this.limits = properties.generation();
        this.rules = rules;
        this.hosts = new ResourceHosts(limits.resourceHosts());
    }

    /** Different for other limits too, so that changing a setting stops plans made under the old one being served. */
    String version() {
        return VERSION + "-" + ContentHash.of(limits.toString().getBytes(StandardCharsets.UTF_8)).substring(0, 12);
    }

    Result check(String draft, PlanRequest request, SafetyReview.Case safety)
            throws CallFailedException, InterruptedException {
        PlanReader.Read read = PlanReader.read(draft);
        if (read.plan() == null) {
            return rejected(Stage.SCHEMA, read.problems());
        }
        PlanBlueprint plan = rules.clean(hosts.filter(read.plan()));
        List<PlanProblem> problems = rules.fieldProblems(plan);
        if (!problems.isEmpty()) {
            return rejected(Stage.SCHEMA, problems);
        }
        problems = rules.graphProblems(plan);
        if (!problems.isEmpty()) {
            return rejected(Stage.GRAPH, problems);
        }
        problems = feasibility(plan);
        if (!problems.isEmpty()) {
            return rejected(Stage.FEASIBILITY, problems);
        }
        problems = resources(plan, request);
        if (!problems.isEmpty()) {
            return rejected(Stage.RESOURCES, problems);
        }
        return switch (safety.plan(plan)) {
            case SafetyReview.Allowed allowed -> passed(plan, allowed);
            case SafetyReview.Refused refused -> new Rejected(Stage.SAFETY, details(refused), refused.isRepairable());
        };
    }

    private Passed passed(PlanBlueprint plan, SafetyReview.Allowed allowed) {
        if (allowed.health() == null) {
            return new Passed(plan, allowed.approval(), null);
        }
        PlanBlueprint whole = DisclaimerStep.before(plan, allowed.health().disclaimer());
        // The step is ours, so the model cannot put anything right that is wrong now.
        if (!rules.clean(whole).equals(whole) || !rules.fieldProblems(whole).isEmpty()
                || !rules.graphProblems(whole).isEmpty()) {
            throw new IllegalStateException("The plan is not valid with the disclaimer");
        }
        return new Passed(whole, null, allowed.health());
    }

    private List<PlanProblem> feasibility(PlanBlueprint plan) {
        List<PlanProblem> problems = new ArrayList<>();
        int size = plan.nodes().size();
        if (size < limits.minNodes()) {
            problems.add(new PlanProblem("TOO_FEW_NODES", List.of(), limits.minNodes()));
        } else if (size > limits.maxNodes()) {
            problems.add(new PlanProblem("TOO_MANY_NODES", List.of(), limits.maxNodes()));
        }
        Map<String, Integer> titles = new HashMap<>();
        for (int i = 0; i < size; i++) {
            PlanNode node = plan.nodes().get(i);
            String at = "nodes[" + i + "]";
            if (node.estimatedMinutes() < limits.minNodeMinutes()) {
                problems.add(new PlanProblem("TOO_SMALL", at + ".estimatedMinutes", limits.minNodeMinutes()));
            } else if (node.estimatedMinutes() > limits.maxNodeMinutes()) {
                problems.add(new PlanProblem("TOO_LARGE", at + ".estimatedMinutes", limits.maxNodeMinutes()));
            }
            if (node.checklist().isEmpty()) {
                problems.add(new PlanProblem("EMPTY", at + ".checklist"));
            }
            if (node.checklist().stream().mapToInt(PlanItem::estimatedMinutes).sum() > node.estimatedMinutes()) {
                problems.add(new PlanProblem("MORE_MINUTES_THAN_ITS_NODE", at + ".checklist",
                        node.estimatedMinutes()));
            }
            Integer same = titles.putIfAbsent(plain(node.title()), i);
            if (same != null) {
                problems.add(new PlanProblem("DUPLICATE_TITLE", List.of("nodes[" + same + "]", at), null));
            }
        }
        return problems;
    }

    /** Titles that differ only in case, spaces or punctuation are the same step twice. */
    private static String plain(String title) {
        String letters = title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}+#]+", " ").strip();
        return letters.isEmpty() ? title : letters;
    }

    private static List<PlanProblem> resources(PlanBlueprint plan, PlanRequest request) {
        List<PlanProblem> problems = new ArrayList<>();
        for (int i = 0; i < plan.nodes().size(); i++) {
            List<PlanResource> resources = plan.nodes().get(i).resources();
            for (int j = 0; j < resources.size(); j++) {
                String at = "nodes[" + i + "].resources[" + j + "]";
                if (request.cost() == PlanCost.FREE_ONLY && resources.get(j).cost() != ResourceCost.FREE) {
                    problems.add(new PlanProblem("NOT_FREE", at + ".cost"));
                }
                String language = resources.get(j).language();
                if (!LANGUAGE.matcher(language).matches()) {
                    problems.add(new PlanProblem("NOT_A_LANGUAGE", at + ".language"));
                } else if (request.language() != null && !main(language).equals(main(request.language()))) {
                    problems.add(new PlanProblem("OTHER_LANGUAGE", at + ".language"));
                }
            }
        }
        return problems;
    }

    /** Someone who wants American English can use a British page. */
    private static String main(String language) {
        return language.split("-", 2)[0].toLowerCase(Locale.ROOT);
    }

    private static Rejected rejected(Stage stage, List<PlanProblem> problems) {
        return new Rejected(stage, details(stage, problems), true);
    }

    private static JsonNode details(Stage stage, List<PlanProblem> problems) {
        ObjectNode details = JsonNodeFactory.instance.objectNode().put("stage", stage.name());
        ArrayNode list = details.putArray("problems");
        problems.stream().limit(MOST_PROBLEMS).forEach(problem -> {
            ObjectNode each = list.addObject().put("code", problem.code());
            if (!problem.at().isEmpty()) {
                ArrayNode places = each.putArray("at");
                problem.at().stream().limit(MOST_PLACES).forEach(places::add);
            }
            if (problem.limit() != null) {
                each.put("limit", problem.limit());
            }
        });
        return details;
    }

    /** What a refusal by the safety review leaves behind. */
    static JsonNode details(SafetyReview.Refused refused) {
        ObjectNode details = JsonNodeFactory.instance.objectNode().put("stage", Stage.SAFETY.name());
        ArrayNode problems = details.putArray("problems");
        for (String reason : refused.reasons()) {
            ObjectNode problem = problems.addObject().put("code", reason);
            if (reason.equals(SafetyPolicy.TARGET_OUT_OF_BOUNDS)) {
                problem.set("limits", limits(refused.exceeded()));
            }
        }
        return details;
    }

    /** The limits of a health plan, as the model is told them. */
    static ArrayNode limits(List<Measure> measures) {
        ArrayNode limits = JsonNodeFactory.instance.arrayNode();
        measures.forEach(measure -> limits.addObject().put("measure", measure.code()).put("meaning", measure.meaning())
                .put("unit", measure.unit()).put("lowest", measure.min()).put("highest", measure.max()));
        return limits;
    }

    /** For a draft that leaves no room for the safety review. */
    static JsonNode tooLongToReview() {
        return details(Stage.SAFETY, List.of(new PlanProblem("TOO_LONG", List.of(), null)));
    }

    /** For a draft that was cut off, so that the next one is shorter. */
    static JsonNode truncated() {
        return details(Stage.SCHEMA, List.of(new PlanProblem("CUT_OFF_BY_LENGTH_LIMIT", List.of(), null)));
    }
}
