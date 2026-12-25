package com.questengine.blueprint;

import com.questengine.graph.GraphEdge;
import com.questengine.graph.GraphFailureCode;
import com.questengine.graph.GraphLimits;
import com.questengine.graph.GraphNode;
import com.questengine.graph.GraphValidator;
import com.questengine.graph.SkillGraph;
import com.questengine.graph.ValidationResult;
import com.questengine.shared.config.QuestEngineProperties;
import java.util.Set;
import org.springframework.stereotype.Component;

/** A draft as the graph the core validates, under the configured limits. User saves and templates both go through it. */
@Component
class DraftGraph {

    /** The failures that mean a graph is too large, so that no other failure of it needs listing. */
    static final Set<GraphFailureCode> OVER_LIMIT =
            Set.of(GraphFailureCode.TOO_MANY_NODES, GraphFailureCode.TOO_MANY_EDGES);

    private final GraphLimits limits;

    DraftGraph(QuestEngineProperties properties) {
        this.limits = new GraphLimits(properties.graph().maxNodes(), properties.graph().maxEdges());
    }

    GraphLimits limits() {
        return limits;
    }

    /** The draft's nodes and edges must not hold nulls. */
    ValidationResult validate(DraftRequest draft) {
        SkillGraph graph = new SkillGraph(
                draft.nodes().stream()
                        .map(node -> new GraphNode(node.key(), node.estimatedMinutes(), node.requiredGoal(),
                                node.prerequisiteMode()))
                        .toList(),
                draft.edges().stream().map(edge -> new GraphEdge(edge.from(), edge.to())).toList());
        return GraphValidator.validate(graph, limits);
    }
}
