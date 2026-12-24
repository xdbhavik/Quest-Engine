package com.questengine.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/** The validation gates of project plan section 6.1. */
public final class GraphValidator {

    private static final Comparator<GraphFailure> ORDER = GraphValidator::compare;
    private static final Comparator<GraphEdge> EDGE_ORDER =
            Comparator.comparing(GraphEdge::from).thenComparing(GraphEdge::to);

    private GraphValidator() {
    }

    public static ValidationResult validate(SkillGraph graph, GraphLimits limits) {
        Objects.requireNonNull(limits, "limits");
        Adjacency adjacency = Adjacency.of(graph);
        List<GraphFailure> failures = new ArrayList<>();

        for (List<String> cycle : adjacency.cycles()) {
            failures.add(new GraphFailure(GraphFailureCode.CYCLE, cycle,
                    "These nodes depend on each other in a cycle. Remove one of the links between them."));
        }
        checkGoals(graph, adjacency, failures);
        checkEdges(graph, adjacency, failures);
        checkNodeKeys(graph, failures);
        checkModes(graph, failures);
        checkLimits(graph, limits, failures);
        failures.sort(ORDER);

        return failures.isEmpty()
                ? new ValidationResult.Valid(GraphLayers.of(graph))
                : new ValidationResult.Invalid(failures);
    }

    /** A goal is terminal when nothing comes after it, and every node must lead to a terminal required goal. */
    private static void checkGoals(SkillGraph graph, Adjacency adjacency, List<GraphFailure> failures) {
        Set<String> required = new HashSet<>();
        for (GraphNode node : graph.nodes()) {
            if (node.requiredGoal()) {
                required.add(node.key());
            }
        }
        List<String> terminal = new ArrayList<>();
        Deque<String> toVisit = new ArrayDeque<>();
        for (String key : adjacency.keys()) {
            if (adjacency.successors(key).isEmpty()) {
                terminal.add(key);
                if (required.contains(key)) {
                    toVisit.add(key);
                }
            }
        }
        if (toVisit.isEmpty()) {
            failures.add(new GraphFailure(GraphFailureCode.NO_TERMINAL_GOAL, terminal,
                    "Mark at least one final node, with nothing after it, as a required goal."));
            return;
        }

        Set<String> leading = new HashSet<>(toVisit);
        while (!toVisit.isEmpty()) {
            for (String before : adjacency.predecessors(toVisit.remove())) {
                if (leading.add(before)) {
                    toVisit.add(before);
                }
            }
        }
        List<String> stranded = new ArrayList<>();
        for (String key : adjacency.keys()) {
            if (!leading.contains(key)) {
                stranded.add(key);
            }
        }
        if (!stranded.isEmpty()) {
            failures.add(new GraphFailure(GraphFailureCode.NO_PATH_TO_GOAL, stranded,
                    "These nodes do not lead to a required final goal. Link each one to a goal or remove it."));
        }
    }

    /** Each problem is reported once for each distinct link, however often the link is repeated. */
    private static void checkEdges(SkillGraph graph, Adjacency adjacency, List<GraphFailure> failures) {
        // Trees, not hashing: a record of two keys is not Comparable, so colliding hashes would take quadratic time.
        Set<GraphEdge> seen = new TreeSet<>(EDGE_ORDER);
        Set<GraphEdge> repeated = new TreeSet<>(EDGE_ORDER);
        for (GraphEdge edge : graph.edges()) {
            if (!seen.add(edge)) {
                repeated.add(edge);
            }
        }
        for (GraphEdge edge : seen) {
            List<String> ends = List.of(edge.from(), edge.to());
            if (!adjacency.contains(edge.from()) || !adjacency.contains(edge.to())) {
                failures.add(new GraphFailure(GraphFailureCode.MISSING_ENDPOINT, ends,
                        "A link points to a node that does not exist."));
            }
            if (repeated.contains(edge)) {
                failures.add(new GraphFailure(GraphFailureCode.DUPLICATE_EDGE, ends,
                        "This link appears more than once."));
            }
            if (edge.from().equals(edge.to())) {
                failures.add(new GraphFailure(GraphFailureCode.SELF_EDGE, List.of(edge.from()),
                        "A node cannot be its own prerequisite."));
            }
        }
    }

    private static void checkNodeKeys(SkillGraph graph, List<GraphFailure> failures) {
        Set<String> seen = new HashSet<>();
        Set<String> repeated = new TreeSet<>();
        for (GraphNode node : graph.nodes()) {
            if (!seen.add(node.key())) {
                repeated.add(node.key());
            }
        }
        if (!repeated.isEmpty()) {
            failures.add(new GraphFailure(GraphFailureCode.DUPLICATE_NODE_KEY, List.copyOf(repeated),
                    "More than one node uses the same key."));
        }
    }

    /** Project plan section 6.2: every prerequisite is mandatory in v1. */
    private static void checkModes(SkillGraph graph, List<GraphFailure> failures) {
        Set<String> unsupported = new TreeSet<>();
        for (GraphNode node : graph.nodes()) {
            if (!GraphNode.ALL.equals(node.prerequisiteMode())) {
                unsupported.add(node.key());
            }
        }
        if (!unsupported.isEmpty()) {
            failures.add(new GraphFailure(GraphFailureCode.UNSUPPORTED_PREREQUISITE_MODE, List.copyOf(unsupported),
                    "Every prerequisite is required. Alternative prerequisites are not supported."));
        }
    }

    /** Counts what was sent, repeats included. The other gates still run, as all of them stay close to linear. */
    private static void checkLimits(SkillGraph graph, GraphLimits limits, List<GraphFailure> failures) {
        if (graph.nodes().size() > limits.maxNodes()) {
            failures.add(new GraphFailure(GraphFailureCode.TOO_MANY_NODES, List.of(),
                    "A roadmap can have at most " + limits.maxNodes() + " nodes."));
        }
        if (graph.edges().size() > limits.maxEdges()) {
            failures.add(new GraphFailure(GraphFailureCode.TOO_MANY_EDGES, List.of(),
                    "A roadmap can have at most " + limits.maxEdges() + " links."));
        }
    }

    /** By code, then by keys, so that the order of the input never shows. */
    private static int compare(GraphFailure left, GraphFailure right) {
        int order = left.code().compareTo(right.code());
        for (int i = 0; order == 0 && i < Math.min(left.nodeKeys().size(), right.nodeKeys().size()); i++) {
            order = left.nodeKeys().get(i).compareTo(right.nodeKeys().get(i));
        }
        return order != 0 ? order : Integer.compare(left.nodeKeys().size(), right.nodeKeys().size());
    }
}
