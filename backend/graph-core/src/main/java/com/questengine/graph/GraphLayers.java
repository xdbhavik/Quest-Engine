package com.questengine.graph;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The shape of a sound graph.
 *
 * @param levels         each node's level, in key order: the number of links on the longest chain from a node with no
 *                       prerequisite, which is 0 for those nodes
 * @param parallelGroups the nodes of level 0, then of level 1 and so on, each group in key order. Nodes on one level
 *                       never depend on each other, so they can be worked on side by side
 * @param criticalPath   computed from the estimated minutes
 */
public record GraphLayers(Map<String, Integer> levels, List<List<String>> parallelGroups, CriticalPath criticalPath) {

    public GraphLayers {
        levels = Collections.unmodifiableMap(new LinkedHashMap<>(levels));
        parallelGroups = parallelGroups.stream().map(List::copyOf).toList();
    }

    /**
     * Computes levels, parallel groups and the critical path. The graph limits are not checked here.
     *
     * @throws IllegalArgumentException if the graph is structurally invalid
     */
    public static GraphLayers of(SkillGraph graph) {
        Adjacency adjacency = Adjacency.requireSound(graph);
        Map<String, Integer> depth = new LinkedHashMap<>();
        for (String key : adjacency.topologicalOrder()) {
            int level = 0;
            for (String before : adjacency.predecessors(key)) {
                level = Math.max(level, depth.get(before) + 1);
            }
            depth.put(key, level);
        }

        Map<String, Integer> levels = new LinkedHashMap<>();
        List<List<String>> groups = new ArrayList<>();
        for (String key : adjacency.keys()) {
            int level = depth.get(key);
            levels.put(key, level);
            while (groups.size() <= level) {
                groups.add(new ArrayList<>());
            }
            groups.get(level).add(key);
        }
        return new GraphLayers(levels, groups, CriticalPath.of(graph, GraphNode::estimatedMinutes));
    }
}
