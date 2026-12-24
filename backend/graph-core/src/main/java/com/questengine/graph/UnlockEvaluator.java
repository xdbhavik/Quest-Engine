package com.questengine.graph;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Which nodes a learner may work on (project plan section 6.2). A prerequisite holds when the node before is completed
 * or credited by placement. Keys in the progress sets that are not in the graph are ignored.
 *
 * <p>Both methods expect a graph that passed validation and throw {@link IllegalArgumentException} for one that is
 * structurally invalid.
 */
public final class UnlockEvaluator {

    private UnlockEvaluator() {
    }

    /**
     * Whether every prerequisite of a node holds, whatever the node's own progress. A reopened node is available if
     * this is true and locked if not.
     *
     * @throws IllegalArgumentException if the graph has no node with this key
     */
    public static boolean prerequisitesHold(SkillGraph graph, String nodeKey, Set<String> completed,
            Set<String> credited) {
        Objects.requireNonNull(nodeKey, "nodeKey");
        Adjacency adjacency = Adjacency.requireSound(graph);
        if (!adjacency.contains(nodeKey)) {
            throw new IllegalArgumentException("The graph has no such node");
        }
        return holds(adjacency, nodeKey, completed, credited);
    }

    /** The nodes that are neither completed nor credited and whose prerequisites hold, in key order. */
    public static Set<String> eligible(SkillGraph graph, Set<String> completed, Set<String> credited) {
        Adjacency adjacency = Adjacency.requireSound(graph);
        SortedSet<String> eligible = new TreeSet<>();
        for (String key : adjacency.keys()) {
            if (!completed.contains(key) && !credited.contains(key) && holds(adjacency, key, completed, credited)) {
                eligible.add(key);
            }
        }
        return Collections.unmodifiableSortedSet(eligible);
    }

    private static boolean holds(Adjacency adjacency, String key, Set<String> completed, Set<String> credited) {
        return adjacency.predecessors(key).stream()
                .allMatch(before -> completed.contains(before) || credited.contains(before));
    }
}
