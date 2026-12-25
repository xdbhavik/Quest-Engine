package com.questengine.progress;

import com.questengine.blueprint.PlacementQuestion;
import com.questengine.blueprint.StartingLevel;
import com.questengine.blueprint.VersionView;
import com.questengine.graph.GraphEdge;
import com.questengine.graph.GraphNode;
import com.questengine.graph.SkillGraph;
import com.questengine.graph.UnlockEvaluator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Which nodes a learner may be credited for when enrolling, and where every other node starts (project plan, sections
 * 4.3.1 and 6.2). Credit is applied first. It is not completion, so it earns nothing.
 */
final class Placement {

    private Placement() {
    }

    /**
     * The confirmed keys that cannot be credited, in the order given. A key can be if the version has a placement
     * question for it, the declared level reaches that question, it is not a required goal and all its prerequisites are
     * confirmed too.
     */
    static Set<UUID> refused(VersionView version, List<PlacementQuestion> questions, StartingLevel declared,
            Set<UUID> confirmed) {
        Map<UUID, StartingLevel> from = questions.stream()
                .collect(Collectors.toMap(PlacementQuestion::nodeKey, PlacementQuestion::from));
        Set<UUID> goals = version.nodes().stream()
                .filter(VersionView.NodeView::requiredGoal)
                .map(VersionView.NodeView::key)
                .collect(Collectors.toSet());
        Set<UUID> refused = new LinkedHashSet<>();
        for (UUID key : confirmed) {
            StartingLevel needed = from.get(key);
            boolean prerequisitesConfirmed = version.edges().stream()
                    .filter(edge -> edge.to().equals(key))
                    .allMatch(edge -> confirmed.contains(edge.from()));
            if (needed == null || needed.compareTo(declared) > 0 || goals.contains(key) || !prerequisitesConfirmed) {
                refused.add(key);
            }
        }
        return refused;
    }

    /**
     * The first state of every node that is not credited, in the version's node order: AVAILABLE if all its
     * prerequisites are credited, otherwise LOCKED.
     */
    static Map<UUID, NodeState> start(VersionView version, Set<UUID> credited) {
        SkillGraph graph = graph(version);
        Set<String> eligible = UnlockEvaluator.eligible(graph, Set.of(),
                credited.stream().map(UUID::toString).collect(Collectors.toSet()));
        Map<UUID, NodeState> states = new LinkedHashMap<>();
        for (VersionView.NodeView node : version.nodes()) {
            if (!credited.contains(node.key())) {
                states.put(node.key(),
                        eligible.contains(node.key().toString()) ? NodeState.AVAILABLE : NodeState.LOCKED);
            }
        }
        return states;
    }

    /** A version's nodes and edges as the graph rules take them, with keys as text. */
    static SkillGraph graph(VersionView version) {
        return new SkillGraph(
                version.nodes().stream()
                        .map(node -> new GraphNode(node.key().toString(), node.estimatedMinutes(),
                                node.requiredGoal()))
                        .toList(),
                version.edges().stream()
                        .map(edge -> new GraphEdge(edge.from().toString(), edge.to().toString()))
                        .toList());
    }
}
