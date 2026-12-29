package com.questengine.blueprint;

import java.util.List;

/**
 * A generated plan before it is anybody's roadmap: the graph and its texts, with no user, job or stored key. Nothing is
 * checked or cleaned here.
 */
public record PlanBlueprint(List<PlanNode> nodes, List<PlanEdge> edges) {

    /** @param key names the node within this plan only. A stored copy gets keys of its own. */
    public record PlanNode(
            String key,
            String title,
            String description,
            int tier,
            int estimatedMinutes,
            boolean requiredGoal,
            List<PlanItem> checklist,
            List<PlanResource> resources) {
    }

    public record PlanItem(String label, int estimatedMinutes) {
    }

    public record PlanResource(
            ResourceKind kind,
            String url,
            String title,
            ResourceCost cost,
            String language,
            ResourceLevel level) {
    }

    public record PlanEdge(String from, String to) {
    }
}
