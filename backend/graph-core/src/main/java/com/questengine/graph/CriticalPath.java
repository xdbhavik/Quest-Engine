package com.questengine.graph;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * The chain of nodes with the most minutes of work, and how close every node comes to it.
 *
 * <p>A node's weight is the minutes on the longest path through it, divided by the minutes on the longest path in the
 * graph. It runs from 0 to 1, and is 0 everywhere when no minutes are left.
 *
 * @param nodeKeys     one longest path, from a node with no prerequisite to a final node; ties take the smallest key at
 *                     the start and at each step
 * @param totalMinutes the minutes on that path
 * @param weights      the weight of every node, in key order
 */
public record CriticalPath(List<String> nodeKeys, long totalMinutes, Map<String, Double> weights) {

    public CriticalPath {
        nodeKeys = List.copyOf(nodeKeys);
        weights = Collections.unmodifiableMap(new LinkedHashMap<>(weights));
    }

    /**
     * Computes the critical path with the given minutes for each node, such as the minutes still left to a learner. The
     * graph limits are not checked here.
     *
     * @throws IllegalArgumentException if the graph is structurally invalid or a node has negative minutes
     */
    public static CriticalPath of(SkillGraph graph, ToIntFunction<GraphNode> remainingMinutes) {
        Adjacency adjacency = Adjacency.requireSound(graph);
        Map<String, Long> minutes = new HashMap<>();
        for (GraphNode node : graph.nodes()) {
            int value = remainingMinutes.applyAsInt(node);
            if (value < 0) {
                throw new IllegalArgumentException("Remaining minutes must not be negative");
            }
            minutes.put(node.key(), (long) value);
        }
        List<String> order = adjacency.topologicalOrder();

        // The longest path that ends at each node, and the longest that starts there, both counting the node itself.
        Map<String, Long> endingAt = new HashMap<>();
        for (String key : order) {
            endingAt.put(key, minutes.get(key) + longest(adjacency.predecessors(key), endingAt));
        }
        Map<String, Long> startingAt = new HashMap<>();
        for (int i = order.size() - 1; i >= 0; i--) {
            String key = order.get(i);
            startingAt.put(key, minutes.get(key) + longest(adjacency.successors(key), startingAt));
        }
        long total = longest(order, startingAt);

        List<String> path = new ArrayList<>();
        for (String key : adjacency.keys()) {
            if (adjacency.predecessors(key).isEmpty() && startingAt.get(key) == total) {
                path.add(key);
                break;
            }
        }
        if (!path.isEmpty()) {
            String current = path.get(0);
            while (!adjacency.successors(current).isEmpty()) {
                long rest = startingAt.get(current) - minutes.get(current);
                for (String next : adjacency.successors(current)) {
                    if (startingAt.get(next) == rest) {
                        current = next;
                        break;
                    }
                }
                path.add(current);
            }
        }

        Map<String, Double> weights = new LinkedHashMap<>();
        for (String key : adjacency.keys()) {
            long through = endingAt.get(key) + startingAt.get(key) - minutes.get(key);
            weights.put(key, total == 0 ? 0.0 : (double) through / total);
        }
        return new CriticalPath(path, total, weights);
    }

    private static long longest(Iterable<String> keys, Map<String, Long> lengths) {
        long longest = 0;
        for (String key : keys) {
            longest = Math.max(longest, lengths.get(key));
        }
        return longest;
    }
}
