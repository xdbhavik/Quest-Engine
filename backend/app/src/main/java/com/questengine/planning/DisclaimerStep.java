package com.questengine.planning;

import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.PlanBlueprint.PlanEdge;
import com.questengine.blueprint.PlanBlueprint.PlanItem;
import com.questengine.blueprint.PlanBlueprint.PlanNode;
import com.questengine.planning.SafetyPolicy.Disclaimer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Puts the approved disclaimer in front of a health plan (task 2.5.3), as a step that has to be done before anything else
 * can begin. The model neither writes it nor is told its words.
 */
final class DisclaimerStep {

    private static final String KEY = "disclaimer";
    /** (P) Too short to count as the activity of a day, which takes five. */
    private static final int MINUTES = 1;

    private DisclaimerStep() {
    }

    static PlanBlueprint before(PlanBlueprint plan, Disclaimer disclaimer) {
        Set<String> keys = plan.nodes().stream().map(PlanNode::key).collect(Collectors.toSet());
        String key = KEY;
        for (int i = 2; keys.contains(key); i++) {
            key = KEY + "-" + i;
        }
        List<PlanNode> nodes = new ArrayList<>();
        nodes.add(new PlanNode(key, disclaimer.title(), disclaimer.text(), 1, MINUTES, false,
                List.of(new PlanItem(disclaimer.confirm(), MINUTES)), List.of()));
        nodes.addAll(plan.nodes());
        List<PlanEdge> edges = new ArrayList<>();
        for (PlanNode start : starts(plan)) {
            edges.add(new PlanEdge(key, start.key()));
        }
        edges.addAll(plan.edges());
        return new PlanBlueprint(List.copyOf(nodes), List.copyOf(edges));
    }

    /** Whether nothing in the plan can begin before exactly this disclaimer. The plan must have no cycle. */
    static boolean comesFirst(PlanBlueprint plan, Disclaimer disclaimer) {
        List<PlanNode> starts = starts(plan);
        return starts.size() == 1 && starts.getFirst().title().equals(disclaimer.title())
                && disclaimer.text().equals(starts.getFirst().description())
                && starts.getFirst().checklist().stream().map(PlanItem::label).toList()
                        .equals(List.of(disclaimer.confirm()));
    }

    /** The steps that nothing has to be done before. */
    private static List<PlanNode> starts(PlanBlueprint plan) {
        Set<String> later = plan.edges().stream().map(PlanEdge::to).collect(Collectors.toSet());
        return plan.nodes().stream().filter(node -> !later.contains(node.key())).toList();
    }
}
