package com.questengine.planning;

import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.PlanBlueprint.PlanEdge;
import com.questengine.blueprint.PlanBlueprint.PlanItem;
import com.questengine.blueprint.PlanBlueprint.PlanNode;
import com.questengine.blueprint.PlanBlueprint.PlanResource;
import com.questengine.blueprint.ResourceCost;
import com.questengine.blueprint.ResourceKind;
import com.questengine.blueprint.ResourceLevel;
import com.questengine.blueprint.StartingLevel;
import java.util.List;

/** Made-up requests and plans for the cache tests. */
final class Plans {

    static final PlanResource RESOURCE = new PlanResource(ResourceKind.DOC, "https://example.com/guide", "Guide",
            ResourceCost.FREE, "en", ResourceLevel.BEGINNER);

    private Plans() {
    }

    static PlanRequest request(String topic) {
        return new PlanRequest(topic, StartingLevel.BEGINNER, "en", PlanCost.ANY, null);
    }

    static ShareableRequest shareable(PlanRequest request) {
        return ShareableRequest.screen(request).shareable().orElseThrow();
    }

    static ShareablePlan shareable(PlanBlueprint plan) {
        return ShareablePlan.screen(plan).shareable().orElseThrow();
    }

    static PlanNode node(String key, String title, String description, String label, PlanResource resource) {
        return new PlanNode(key, title, description, 1, 60, true, List.of(new PlanItem(label, 30)),
                List.of(resource));
    }

    static PlanBlueprint plan(PlanNode second) {
        return new PlanBlueprint(
                List.of(new PlanNode("basics", "The basics", null, 1, 30, false, List.of(), List.of()), second),
                List.of(new PlanEdge("basics", second.key())));
    }

    static PlanBlueprint plan() {
        return plan(node("a-game", "Write a game",
                "Install the tools \u2013 then read \u201cchapter one\u201d.\nDo the exercises in main.cpp, e.g. 1.2.",
                "Handle the input/output (I/O)", RESOURCE));
    }
}
