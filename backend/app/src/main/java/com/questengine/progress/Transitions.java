package com.questengine.progress;

import com.questengine.graph.GraphEdge;
import com.questengine.graph.SkillGraph;
import com.questengine.graph.UnlockEvaluator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * How a learner's nodes may change (project plan, sections 6.2 and 6.4, decision C4). Credited nodes have no progress:
 * they allow no action, never change and count as satisfied prerequisites.
 */
final class Transitions {

    enum Action {
        START, ABANDON, COMPLETE, REOPEN
    }

    /**
     * @param prerequisiteReopened whether a node that was started or completed no longer has all its prerequisites
     */
    record Progress(NodeState state, boolean prerequisiteReopened) {
    }

    private Transitions() {
    }

    /**
     * The state an action leads to, or empty if it is not allowed. Completing a completed node is allowed and leaves it
     * as it is.
     *
     * @param state             null for a credited node
     * @param prerequisitesHold whether every prerequisite is completed or credited, which decides where a node that is
     *                          abandoned or reopened goes
     */
    static Optional<NodeState> next(Action action, NodeState state, boolean prerequisitesHold) {
        NodeState released = prerequisitesHold ? NodeState.AVAILABLE : NodeState.LOCKED;
        NodeState next = switch (action) {
            case START -> state == NodeState.AVAILABLE ? NodeState.IN_PROGRESS : null;
            case ABANDON -> state == NodeState.IN_PROGRESS ? released : null;
            case COMPLETE -> state == NodeState.IN_PROGRESS || state == NodeState.COMPLETED
                    ? NodeState.COMPLETED
                    : null;
            case REOPEN -> state == NodeState.COMPLETED ? released : null;
        };
        return Optional.ofNullable(next);
    }

    /**
     * What follows for the direct successors of a node that was just completed or reopened. A locked or available one
     * follows its prerequisites. A started or completed one keeps its state and is flagged while they do not hold.
     * Nodes further on depend only on their own prerequisites, which have not changed.
     *
     * @param progress every node that is not credited, with the changed node already in its new state
     * @return only the successors that change
     */
    static Map<UUID, Progress> settle(SkillGraph graph, UUID changed, Map<UUID, Progress> progress,
            Set<UUID> credited) {
        Map<UUID, Progress> changes = new LinkedHashMap<>();
        for (GraphEdge edge : graph.edges()) {
            UUID key = UUID.fromString(edge.to());
            if (!edge.from().equals(changed.toString()) || credited.contains(key)) {
                continue;
            }
            Progress before = progress.get(key);
            boolean holds = holds(graph, key, progress, credited);
            Progress after = switch (before.state()) {
                case LOCKED, AVAILABLE ->
                        new Progress(holds ? NodeState.AVAILABLE : NodeState.LOCKED, false);
                case IN_PROGRESS, COMPLETED -> new Progress(before.state(), !holds);
            };
            if (!after.equals(before)) {
                changes.put(key, after);
            }
        }
        return changes;
    }

    /** Whether every prerequisite of a node is completed or credited. */
    static boolean holds(SkillGraph graph, UUID node, Map<UUID, Progress> progress, Set<UUID> credited) {
        Set<String> completed = progress.entrySet().stream()
                .filter(other -> other.getValue().state() == NodeState.COMPLETED)
                .map(other -> other.getKey().toString())
                .collect(Collectors.toSet());
        Set<String> placed = credited.stream().map(UUID::toString).collect(Collectors.toSet());
        return UnlockEvaluator.prerequisitesHold(graph, node.toString(), completed, placed);
    }
}
