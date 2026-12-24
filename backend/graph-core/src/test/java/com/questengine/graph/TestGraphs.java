package com.questengine.graph;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/** Short ways to write graphs in tests. */
final class TestGraphs {

    static final GraphLimits DEFAULTS = new GraphLimits(200, 1000);

    private TestGraphs() {
    }

    /** A required goal of 10 minutes. */
    static GraphNode goal(String key) {
        return new GraphNode(key, 10, true);
    }

    static GraphNode node(String key) {
        return new GraphNode(key, 10, false);
    }

    static GraphNode node(String key, int minutes) {
        return new GraphNode(key, minutes, false);
    }

    /** Edges written as "a>b". */
    static List<GraphEdge> edges(String... links) {
        List<GraphEdge> edges = new ArrayList<>();
        for (String link : links) {
            int arrow = link.indexOf('>');
            edges.add(new GraphEdge(link.substring(0, arrow), link.substring(arrow + 1)));
        }
        return edges;
    }

    static SkillGraph graph(List<GraphNode> nodes, String... links) {
        return new SkillGraph(nodes, edges(links));
    }

    /** n000000 to n000001 and so on, ending in the only goal. */
    static SkillGraph chain(int length) {
        List<GraphNode> nodes = IntStream.range(0, length)
                .mapToObj(i -> new GraphNode(chainKey(i), 1, i == length - 1))
                .toList();
        List<GraphEdge> edges = IntStream.range(1, length)
                .mapToObj(i -> new GraphEdge(chainKey(i - 1), chainKey(i)))
                .toList();
        return new SkillGraph(nodes, edges);
    }

    static String chainKey(int index) {
        return "n%06d".formatted(index);
    }

    /** 200 nodes and 1,000 edges: every node leads to the next six or so, and the last is the goal. */
    static SkillGraph atTheLimits() {
        SkillGraph chain = chain(200);
        List<GraphEdge> edges = new ArrayList<>(chain.edges());
        for (int step = 2; edges.size() < 1000; step++) {
            for (int i = 0; i + step < 200 && edges.size() < 1000; i++) {
                edges.add(new GraphEdge(chainKey(i), chainKey(i + step)));
            }
        }
        return new SkillGraph(chain.nodes(), edges);
    }

    /** The failures of a graph that must be refused. */
    static List<GraphFailure> failures(SkillGraph graph, GraphLimits limits) {
        ValidationResult result = GraphValidator.validate(graph, limits);
        assertThat(result).isInstanceOf(ValidationResult.Invalid.class);
        return ((ValidationResult.Invalid) result).failures();
    }

    static List<GraphFailure> failures(SkillGraph graph) {
        return failures(graph, DEFAULTS);
    }

    /** The node keys of each failure with this code. */
    static List<List<String>> keys(SkillGraph graph, GraphFailureCode code) {
        return failures(graph).stream().filter(failure -> failure.code() == code).map(GraphFailure::nodeKeys).toList();
    }
}
