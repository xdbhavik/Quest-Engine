package com.questengine.blueprint;

import com.questengine.graph.GraphFailure;
import com.questengine.graph.ValidationResult;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * The rules of a user's own save, for a plan that a model wrote (task 2.4.3). The plan's lists must be there and hold
 * no nulls.
 */
@Component
public class PlanRules {

    /** Each is looked up in the whole plan, and a hopeless plan can have thousands. */
    private static final int MOST_FAILURES = 50;

    private final Validator validator;
    private final DraftGraph graph;

    PlanRules(Validator validator, DraftGraph graph) {
        this.validator = validator;
        this.graph = graph;
    }

    /** The plan with its texts as they would be stored, so that what is checked and reviewed is what is kept. */
    public PlanBlueprint clean(PlanBlueprint plan) {
        DraftRequest draft = GeneratedPlans.draft(plan);
        return new PlanBlueprint(
                draft.nodes().stream()
                        .map(node -> new PlanBlueprint.PlanNode(node.key(), node.title(), node.description(),
                                node.tier(), node.estimatedMinutes(), node.requiredGoal(),
                                node.checklist().stream()
                                        .map(item -> new PlanBlueprint.PlanItem(item.label(), item.estimatedMinutes()))
                                        .toList(),
                                node.resources().stream()
                                        .map(link -> new PlanBlueprint.PlanResource(link.kind(), link.url(),
                                                link.title(), link.cost(), link.language(), link.level()))
                                        .toList()))
                        .toList(),
                plan.edges());
    }

    /** Values that are missing, too long, too large and the like. */
    public List<PlanProblem> fieldProblems(PlanBlueprint plan) {
        return validator.validate(GeneratedPlans.draft(plan)).stream()
                .map(PlanRules::problem)
                .sorted(Comparator.comparing((PlanProblem problem) -> problem.at().getFirst())
                        .thenComparing(PlanProblem::code))
                .toList();
    }

    /** The path holds only names of our own fields and positions in lists. */
    private static PlanProblem problem(ConstraintViolation<DraftRequest> violation) {
        String at = violation.getPropertyPath().toString();
        Map<String, Object> rule = violation.getConstraintDescriptor().getAttributes();
        return switch (violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName()) {
            case "NotNull", "NotBlank" -> new PlanProblem("MISSING", at);
            case "Size" -> new PlanProblem("TOO_LONG", at, (Integer) rule.get("max"));
            case "Min" -> new PlanProblem("TOO_SMALL", at, Math.toIntExact((Long) rule.get("value")));
            case "Max" -> new PlanProblem("TOO_LARGE", at, Math.toIntExact((Long) rule.get("value")));
            case "HttpUrl" -> new PlanProblem("NOT_A_WEB_ADDRESS", at);
            default -> new PlanProblem("NOT_ALLOWED", at);
        };
    }

    /** What the graph core has against it. The keys, which the model chose, are turned into positions. */
    public List<PlanProblem> graphProblems(PlanBlueprint plan) {
        if (graph.validate(GeneratedPlans.draft(plan)) instanceof ValidationResult.Invalid invalid) {
            return invalid.failures().stream()
                    .limit(MOST_FAILURES)
                    .map(failure -> new PlanProblem(failure.code().name(), positions(failure, plan), null))
                    .toList();
        }
        return List.of();
    }

    private static List<String> positions(GraphFailure failure, PlanBlueprint plan) {
        List<String> positions = new ArrayList<>();
        switch (failure.code()) {
            case MISSING_ENDPOINT, DUPLICATE_EDGE, SELF_EDGE -> {
                String from = failure.nodeKeys().getFirst();
                String to = failure.nodeKeys().getLast();
                for (int i = 0; i < plan.edges().size(); i++) {
                    PlanBlueprint.PlanEdge edge = plan.edges().get(i);
                    if (edge.from().equals(from) && edge.to().equals(to)) {
                        positions.add("edges[" + i + "]");
                    }
                }
            }
            default -> {
                Set<String> keys = Set.copyOf(failure.nodeKeys());
                for (int i = 0; i < plan.nodes().size(); i++) {
                    if (keys.contains(plan.nodes().get(i).key())) {
                        positions.add("nodes[" + i + "]");
                    }
                }
            }
        }
        return positions;
    }
}
