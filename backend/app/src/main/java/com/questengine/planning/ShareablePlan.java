package com.questengine.planning;

import com.questengine.blueprint.HttpUrlValidator;
import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.PlanBlueprint.PlanEdge;
import com.questengine.blueprint.PlanBlueprint.PlanItem;
import com.questengine.blueprint.PlanBlueprint.PlanNode;
import com.questengine.blueprint.PlanBlueprint.PlanResource;
import com.questengine.planning.Screened.Private;
import com.questengine.planning.Screened.Shareable;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A generated plan in which every text passed the checks its topic did (task 2.2.10). {@link #screen} is the only way
 * to get one. This is not the validation of 2.4 or the safety review of 2.5: a plan needs those as well.
 */
public final class ShareablePlan {

    /** The longest text of a plan, a description. The exact limits are for validation. */
    private static final int MAX_TEXT = 2000;
    private static final Pattern KEY = Pattern.compile("[a-z0-9-]{1,64}");

    private final PlanBlueprint blueprint;

    private ShareablePlan(PlanBlueprint blueprint) {
        this.blueprint = blueprint;
    }

    /** One text in doubt keeps the whole plan private. */
    public static Screened<ShareablePlan> screen(PlanBlueprint plan) {
        return problem(plan)
                .<Screened<ShareablePlan>>map(Private::new)
                .orElseGet(() -> new Shareable<>(new ShareablePlan(copy(plan))));
    }

    PlanBlueprint blueprint() {
        return blueprint;
    }

    private static Optional<PrivateReason> problem(PlanBlueprint plan) {
        if (plan == null || missing(plan.nodes()) || missing(plan.edges()) || plan.nodes().isEmpty()) {
            return Optional.of(PrivateReason.INCOMPLETE);
        }
        Set<String> keys = new HashSet<>();
        for (PlanNode node : plan.nodes()) {
            Optional<PrivateReason> problem = problem(node);
            if (problem.isPresent()) {
                return problem;
            }
            keys.add(node.key());
        }
        // The ends of a link are texts too, so they may only repeat keys that passed.
        for (PlanEdge edge : plan.edges()) {
            if (!keys.contains(edge.from()) || !keys.contains(edge.to())) {
                return Optional.of(PrivateReason.INCOMPLETE);
            }
        }
        return Optional.empty();
    }

    private static Optional<PrivateReason> problem(PlanNode node) {
        if (node.key() == null || !KEY.matcher(node.key()).matches() || missing(node.checklist())
                || missing(node.resources())) {
            return Optional.of(PrivateReason.INCOMPLETE);
        }
        Optional<PrivateReason> problem = text(node.key())
                .or(() -> text(node.title()))
                .or(() -> node.description() == null ? Optional.empty() : text(node.description()));
        for (PlanItem item : node.checklist()) {
            problem = problem.or(() -> text(item.label()));
        }
        for (PlanResource resource : node.resources()) {
            problem = problem.or(() -> resource(resource));
        }
        return problem;
    }

    private static Optional<PrivateReason> resource(PlanResource resource) {
        if (resource.kind() == null || resource.cost() == null || resource.url() == null
                || resource.language() == null
                // http or https, without a user name or password.
                || !new HttpUrlValidator().isValid(resource.url(), null)) {
            return Optional.of(PrivateReason.INCOMPLETE);
        }
        if (!ShareableRequest.isEnglish(resource.language())) {
            return Optional.of(PrivateReason.LANGUAGE);
        }
        return text(resource.title()).or(() -> SharingRules.checkUrl(resource.url()));
    }

    private static Optional<PrivateReason> text(String text) {
        if (text == null || text.isBlank()) {
            return Optional.of(PrivateReason.INCOMPLETE);
        }
        return text.length() > MAX_TEXT ? Optional.of(PrivateReason.TOO_LONG) : SharingRules.checkPlanText(text);
    }

    private static boolean missing(List<?> list) {
        return list == null || list.stream().anyMatch(Objects::isNull);
    }

    /** So that what was checked cannot be changed through a list the caller still holds. */
    private static PlanBlueprint copy(PlanBlueprint plan) {
        return new PlanBlueprint(
                plan.nodes().stream()
                        .map(node -> new PlanNode(node.key(), node.title(), node.description(), node.tier(),
                                node.estimatedMinutes(), node.requiredGoal(), List.copyOf(node.checklist()),
                                List.copyOf(node.resources())))
                        .toList(),
                List.copyOf(plan.edges()));
    }

    @Override
    public String toString() {
        return "ShareablePlan[***]";
    }
}
