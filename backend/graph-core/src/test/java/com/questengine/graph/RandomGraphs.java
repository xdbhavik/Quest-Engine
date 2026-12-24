package com.questengine.graph;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.stream.IntStream;

/** Random graphs that depend only on the generator passed in, so a seed gives the same graphs again. */
final class RandomGraphs {

    private RandomGraphs() {
    }

    /**
     * A valid graph within the default limits. Links only run forward through a hidden order that has nothing to do
     * with the key order, and every final node is a required goal.
     */
    static SkillGraph valid(SplittableRandom random, int size) {
        List<String> order = new ArrayList<>(IntStream.range(0, size).mapToObj("n%04d"::formatted).toList());
        shuffle(order, random);
        Set<GraphEdge> edges = new LinkedHashSet<>();
        int wanted = size < 2 ? 0 : random.nextInt(Math.min(1000, size * 3) + 1);
        for (int i = 0; i < wanted; i++) {
            int from = random.nextInt(size - 1);
            int to = from + 1 + random.nextInt(size - 1 - from);
            edges.add(new GraphEdge(order.get(from), order.get(to)));
        }
        Set<String> followed = new LinkedHashSet<>();
        edges.forEach(edge -> followed.add(edge.from()));
        List<GraphNode> nodes = order.stream()
                .map(key -> new GraphNode(key, random.nextInt(4) == 0 ? 0 : random.nextInt(1, 120),
                        !followed.contains(key) || random.nextInt(8) == 0))
                .toList();
        return new SkillGraph(nodes, List.copyOf(edges));
    }

    /** Adds between one and three links that each close a cycle. The graph needs at least two nodes. */
    static SkillGraph withCycles(SkillGraph graph, SplittableRandom random) {
        Set<GraphEdge> edges = new LinkedHashSet<>(graph.edges());
        int cycles = 1 + random.nextInt(3);
        for (int i = 0; i < cycles; i++) {
            if (graph.edges().isEmpty()) {
                String first = graph.nodes().get(0).key();
                String second = graph.nodes().get(1).key();
                edges.add(new GraphEdge(first, second));
                edges.add(new GraphEdge(second, first));
                continue;
            }
            // Walk a random way forward from a link, then link the end back to the start.
            GraphEdge start = graph.edges().get(random.nextInt(graph.edges().size()));
            String end = start.to();
            while (random.nextBoolean()) {
                String here = end;
                List<GraphEdge> onwards = graph.edges().stream().filter(edge -> edge.from().equals(here)).toList();
                if (onwards.isEmpty()) {
                    break;
                }
                end = onwards.get(random.nextInt(onwards.size())).to();
            }
            edges.add(new GraphEdge(end, start.from()));
        }
        return new SkillGraph(graph.nodes(), List.copyOf(edges));
    }

    /**
     * Takes the goal mark from some nodes and hangs new non-goal nodes off others, or leaves them on their own. The
     * node {@code dead0} is always added and leads nowhere.
     */
    static SkillGraph withDeadEnds(SkillGraph graph, SplittableRandom random) {
        List<GraphNode> nodes = new ArrayList<>();
        for (GraphNode node : graph.nodes()) {
            boolean goal = node.requiredGoal() && random.nextInt(4) != 0;
            nodes.add(new GraphNode(node.key(), node.estimatedMinutes(), goal));
        }
        List<GraphEdge> edges = new ArrayList<>(graph.edges());
        int added = 1 + random.nextInt(4);
        for (int i = 0; i < added; i++) {
            String key = "dead" + i;
            if (random.nextInt(4) != 0) {
                edges.add(new GraphEdge(nodes.get(random.nextInt(nodes.size())).key(), key));
            }
            nodes.add(new GraphNode(key, 5, false));
        }
        return new SkillGraph(nodes, edges);
    }

    /** Breaks a graph in several ways at once, to compare results across input orders. */
    static SkillGraph broken(SkillGraph graph, SplittableRandom random) {
        SkillGraph cyclic = withCycles(graph, random);
        List<GraphNode> nodes = new ArrayList<>(cyclic.nodes());
        List<GraphEdge> edges = new ArrayList<>(cyclic.edges());
        String key = nodes.get(random.nextInt(nodes.size())).key();
        nodes.add(new GraphNode(key, random.nextInt(100), random.nextBoolean(), "ANY"));
        nodes.add(new GraphNode("stray", 5, false));
        edges.add(edges.get(random.nextInt(edges.size())));
        edges.add(new GraphEdge(key, key));
        edges.add(new GraphEdge(key, "missing" + random.nextInt(3)));
        edges.add(new GraphEdge("missing" + random.nextInt(3), key));
        return new SkillGraph(nodes, edges);
    }

    static SkillGraph shuffled(SkillGraph graph, SplittableRandom random) {
        List<GraphNode> nodes = new ArrayList<>(graph.nodes());
        List<GraphEdge> edges = new ArrayList<>(graph.edges());
        shuffle(nodes, random);
        shuffle(edges, random);
        return new SkillGraph(nodes, edges);
    }

    static <T> void shuffle(List<T> list, SplittableRandom random) {
        for (int i = list.size() - 1; i > 0; i--) {
            Collections.swap(list, i, random.nextInt(i + 1));
        }
    }
}
