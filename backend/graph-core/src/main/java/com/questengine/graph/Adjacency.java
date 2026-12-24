package com.questengine.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The neighbours of every node, in key order so that no result depends on input order. Nodes that share a key are one
 * node here. Edges with a missing endpoint and self-edges are left out, and repeated edges count once.
 */
final class Adjacency {

    private final SortedMap<String, SortedSet<String>> successors = new TreeMap<>();
    private final SortedMap<String, SortedSet<String>> predecessors = new TreeMap<>();
    private boolean wellFormed = true;

    private Adjacency(SkillGraph graph) {
        for (GraphNode node : graph.nodes()) {
            if (successors.put(node.key(), new TreeSet<>()) != null) {
                wellFormed = false;
            }
            predecessors.put(node.key(), new TreeSet<>());
        }
        // Keys are all in place, so the sets filled above are not replaced from here on.
        for (GraphEdge edge : graph.edges()) {
            if (edge.from().equals(edge.to()) || !successors.containsKey(edge.from())
                    || !successors.containsKey(edge.to())) {
                wellFormed = false;
                continue;
            }
            if (!successors.get(edge.from()).add(edge.to())) {
                wellFormed = false;
            }
            predecessors.get(edge.to()).add(edge.from());
        }
    }

    static Adjacency of(SkillGraph graph) {
        return new Adjacency(graph);
    }

    /**
     * For work that only makes sense on a sound graph: unique keys, no missing endpoint, self-edge or repeated edge,
     * and no cycle.
     */
    static Adjacency requireSound(SkillGraph graph) {
        Adjacency adjacency = new Adjacency(graph);
        if (!adjacency.wellFormed || adjacency.topologicalOrder().size() != adjacency.successors.size()) {
            throw new IllegalArgumentException("The graph is structurally invalid; validate it first");
        }
        return adjacency;
    }

    /** All node keys, in key order. */
    Iterable<String> keys() {
        return Collections.unmodifiableSet(successors.keySet());
    }

    boolean contains(String key) {
        return successors.containsKey(key);
    }

    SortedSet<String> successors(String key) {
        return Collections.unmodifiableSortedSet(successors.get(key));
    }

    SortedSet<String> predecessors(String key) {
        return Collections.unmodifiableSortedSet(predecessors.get(key));
    }

    /** Kahn's algorithm. Nodes on a cycle, and nodes after one, are missing from the result. */
    List<String> topologicalOrder() {
        Map<String, Integer> waiting = new HashMap<>();
        Deque<String> ready = new ArrayDeque<>();
        predecessors.forEach((key, before) -> {
            waiting.put(key, before.size());
            if (before.isEmpty()) {
                ready.add(key);
            }
        });
        List<String> order = new ArrayList<>(successors.size());
        while (!ready.isEmpty()) {
            String key = ready.remove();
            order.add(key);
            for (String next : successors.get(key)) {
                if (waiting.merge(next, -1, Integer::sum) == 0) {
                    ready.add(next);
                }
            }
        }
        return order;
    }

    /**
     * The groups of two or more nodes that can all reach each other, which are exactly the nodes on cycles. Each group
     * is in key order, and the groups are ordered by their first key.
     *
     * <p>This is Tarjan's algorithm on the nodes Kahn's algorithm could not order, with an explicit stack so that a long
     * cycle cannot overflow the thread's.
     */
    List<List<String>> cycles() {
        Set<String> leftovers = new TreeSet<>(successors.keySet());
        topologicalOrder().forEach(leftovers::remove);

        List<List<String>> groups = new ArrayList<>();
        Map<String, Integer> index = new HashMap<>();
        Map<String, Integer> low = new HashMap<>();
        Deque<String> open = new ArrayDeque<>();
        Set<String> isOpen = new HashSet<>();
        Deque<Visit> path = new ArrayDeque<>();
        for (String root : leftovers) {
            if (index.containsKey(root)) {
                continue;
            }
            path.push(new Visit(root, successors.get(root).iterator()));
            while (!path.isEmpty()) {
                Visit visit = path.peek();
                String key = visit.key();
                if (!index.containsKey(key)) {
                    index.put(key, index.size());
                    low.put(key, index.get(key));
                    open.push(key);
                    isOpen.add(key);
                }
                if (visit.next().hasNext()) {
                    String next = visit.next().next();
                    if (!index.containsKey(next)) {
                        // A node after a leftover one is a leftover too, so this never leaves them.
                        path.push(new Visit(next, successors.get(next).iterator()));
                    } else if (isOpen.contains(next)) {
                        low.merge(key, index.get(next), Math::min);
                    }
                    continue;
                }
                path.pop();
                if (!path.isEmpty()) {
                    low.merge(path.peek().key(), low.get(key), Math::min);
                }
                if (low.get(key).equals(index.get(key))) {
                    List<String> group = new ArrayList<>();
                    String member;
                    do {
                        member = open.pop();
                        isOpen.remove(member);
                        group.add(member);
                    } while (!member.equals(key));
                    if (group.size() > 1) {
                        Collections.sort(group);
                        groups.add(group);
                    }
                }
            }
        }
        groups.sort(Comparator.comparing(group -> group.get(0)));
        return groups;
    }

    private record Visit(String key, Iterator<String> next) {
    }
}
