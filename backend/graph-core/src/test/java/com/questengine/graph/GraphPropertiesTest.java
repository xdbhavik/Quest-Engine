package com.questengine.graph;

import static com.questengine.graph.TestGraphs.DEFAULTS;
import static com.questengine.graph.TestGraphs.failures;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeSet;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;

/**
 * Properties of random graphs. Each run uses a new seed, which every failure names. To replay it, run Maven with
 * {@code -Dgraph.seed=<seed>}.
 */
class GraphPropertiesTest {

    private static final long SEED = Long.getLong("graph.seed", ThreadLocalRandom.current().nextLong());
    private static final int CASES = 200;

    /** Runs a property on many cases, with graph sizes growing from the smallest given up to about 200. */
    private static void forAll(int smallest, BiConsumer<SplittableRandom, Integer> property) {
        SplittableRandom seeds = new SplittableRandom(SEED);
        for (int i = 0; i < CASES; i++) {
            SplittableRandom random = seeds.split();
            int size = smallest + i * (200 - smallest) / (CASES - 1);
            try {
                property.accept(random, size);
            } catch (RuntimeException | AssertionError failure) {
                throw new AssertionError("Failed with -Dgraph.seed=" + SEED + " on case " + i + ": "
                        + failure.getMessage(), failure);
            }
        }
    }

    @Test
    void validGraphsPass() {
        forAll(1, (random, size) -> assertThat(GraphValidator.validate(RandomGraphs.valid(random, size), DEFAULTS))
                .isInstanceOf(ValidationResult.Valid.class));
    }

    @Test
    void anInjectedCycleAlwaysFailsAndNamesExactlyTheNodesOnCycles() {
        forAll(2, (random, size) -> {
            SkillGraph graph = RandomGraphs.withCycles(RandomGraphs.valid(random, size), random);

            List<List<String>> groups = failures(graph).stream()
                    .filter(failure -> failure.code() == GraphFailureCode.CYCLE)
                    .map(GraphFailure::nodeKeys)
                    .toList();

            assertThat(groups).isNotEmpty();
            Map<String, Set<String>> reach = reachability(graph);
            Set<String> onCycles = new TreeSet<>();
            reach.forEach((key, reached) -> {
                if (reached.contains(key)) {
                    onCycles.add(key);
                }
            });
            assertThat(groups.stream().flatMap(List::stream).sorted().toList()).containsExactlyElementsOf(onCycles);
            for (List<String> group : groups) {
                for (String key : group) {
                    // A group is everything this node reaches that also reaches it back.
                    assertThat(reach.get(key).stream().filter(other -> reach.get(other).contains(key)).sorted())
                            .containsExactlyElementsOf(group);
                }
            }
        });
    }

    @Test
    void theNodesThatLeadToNoGoalAreExactlyThoseNamed() {
        AtomicInteger casesWithAGoal = new AtomicInteger();
        forAll(1, (random, size) -> {
            SkillGraph graph = RandomGraphs.withDeadEnds(RandomGraphs.valid(random, size), random);
            Set<String> followed = new HashSet<>();
            graph.edges().forEach(edge -> followed.add(edge.from()));
            Set<String> finalGoals = new HashSet<>();
            graph.nodes().stream().filter(node -> node.requiredGoal() && !followed.contains(node.key()))
                    .forEach(node -> finalGoals.add(node.key()));
            // With no final goal at all, that is the only thing reported.
            Set<String> stranded = new TreeSet<>();
            if (!finalGoals.isEmpty()) {
                casesWithAGoal.incrementAndGet();
                reachability(graph).forEach((key, reached) -> {
                    if (!finalGoals.contains(key) && Collections.disjoint(reached, finalGoals)) {
                        stranded.add(key);
                    }
                });
                assertThat(stranded).contains("dead0");
            }

            List<List<String>> named = failures(graph).stream()
                    .filter(failure -> failure.code() == GraphFailureCode.NO_PATH_TO_GOAL)
                    .map(GraphFailure::nodeKeys)
                    .toList();

            assertThat(named).isEqualTo(stranded.isEmpty() ? List.of() : List.of(List.copyOf(stranded)));
        });
        // Guards against a generator that rarely leaves a goal, which would make the property say little.
        assertThat(casesWithAGoal.get()).as("seed %d", SEED).isGreaterThan(CASES / 2);
    }

    @Test
    void unlockOrderNeverBreaksAPrerequisite() {
        forAll(1, (random, size) -> {
            SkillGraph graph = RandomGraphs.valid(random, size);
            Set<String> completed = new HashSet<>();
            Set<String> credited = new HashSet<>();
            for (GraphNode node : graph.nodes()) {
                if (random.nextInt(10) == 0) {
                    credited.add(node.key());
                }
            }

            for (int step = 0; step <= size; step++) {
                Set<String> done = new HashSet<>(completed);
                done.addAll(credited);
                Set<String> expected = new TreeSet<>();
                graph.nodes().forEach(node -> expected.add(node.key()));
                expected.removeAll(done);
                graph.edges().stream().filter(edge -> !done.contains(edge.from()))
                        .forEach(edge -> expected.remove(edge.to()));

                List<String> eligible = List.copyOf(UnlockEvaluator.eligible(graph, completed, credited));

                assertThat(eligible).containsExactlyElementsOf(expected);
                if (eligible.isEmpty()) {
                    break;
                }
                completed.add(eligible.get(random.nextInt(eligible.size())));
                if (random.nextInt(20) == 0) {
                    credited.add(graph.nodes().get(random.nextInt(size)).key());
                }
            }

            Set<String> done = new HashSet<>(completed);
            done.addAll(credited);
            assertThat(done).hasSize(size);
        });
    }

    @Test
    void inputOrderChangesNothing() {
        forAll(2, (random, size) -> {
            SkillGraph valid = RandomGraphs.valid(random, size);
            for (SkillGraph graph : List.of(valid, RandomGraphs.broken(valid, random))) {
                ValidationResult result = GraphValidator.validate(graph, DEFAULTS);
                ValidationResult shuffled = GraphValidator.validate(RandomGraphs.shuffled(graph, random), DEFAULTS);

                // The text form also shows the order inside the maps.
                assertThat(shuffled).isEqualTo(result);
                assertThat(shuffled.toString()).isEqualTo(result.toString());
            }
        });
    }

    @Test
    void criticalPathsMatchBruteForceOnSmallGraphs() {
        forAll(1, (random, size) -> {
            SkillGraph graph = RandomGraphs.valid(random, 1 + size % 9);
            Map<String, Integer> minutes = new LinkedHashMap<>();
            graph.nodes().forEach(node -> minutes.put(node.key(), node.estimatedMinutes()));
            List<List<String>> paths = allFullPaths(graph);
            long total = paths.stream().mapToLong(path -> length(path, minutes)).max().orElse(0);

            CriticalPath critical = GraphLayers.of(graph).criticalPath();

            assertThat(critical.totalMinutes()).isEqualTo(total);
            assertThat(critical.nodeKeys()).isEqualTo(paths.stream()
                    .filter(path -> length(path, minutes) == total)
                    .min(Comparator.comparing(path -> String.join(",", path)))
                    .orElseThrow());
            critical.weights().forEach((key, weight) -> {
                long through = paths.stream().filter(path -> path.contains(key))
                        .mapToLong(path -> length(path, minutes)).max().orElseThrow();
                assertThat(weight).isEqualTo(total == 0 ? 0.0 : (double) through / total);
            });
        });
    }

    @Test
    void theSameSeedGivesTheSameGraphs() {
        forAll(2, (random, size) -> {
            long seed = random.nextLong();
            SplittableRandom first = new SplittableRandom(seed);
            SplittableRandom second = new SplittableRandom(seed);

            assertThat(RandomGraphs.broken(RandomGraphs.valid(first, size), first))
                    .isEqualTo(RandomGraphs.broken(RandomGraphs.valid(second, size), second));
        });
    }

    /** For each node, every node that one or more links lead to. */
    private static Map<String, Set<String>> reachability(SkillGraph graph) {
        Map<String, List<String>> next = new LinkedHashMap<>();
        graph.nodes().forEach(node -> next.put(node.key(), new ArrayList<>()));
        graph.edges().forEach(edge -> next.get(edge.from()).add(edge.to()));
        Map<String, Set<String>> reach = new LinkedHashMap<>();
        next.forEach((key, direct) -> {
            Set<String> seen = new HashSet<>(direct);
            Deque<String> toVisit = new ArrayDeque<>(seen);
            while (!toVisit.isEmpty()) {
                for (String after : next.get(toVisit.remove())) {
                    if (seen.add(after)) {
                        toVisit.add(after);
                    }
                }
            }
            reach.put(key, seen);
        });
        return reach;
    }

    /** Every way from a node with no prerequisite to a final node. Only for very small graphs. */
    private static List<List<String>> allFullPaths(SkillGraph graph) {
        Set<String> followers = new HashSet<>();
        graph.edges().forEach(edge -> followers.add(edge.to()));
        List<List<String>> paths = new ArrayList<>();
        graph.nodes().stream().map(GraphNode::key).filter(key -> !followers.contains(key))
                .forEach(root -> extend(graph, new ArrayList<>(List.of(root)), paths));
        return paths;
    }

    private static void extend(SkillGraph graph, List<String> path, List<List<String>> paths) {
        String last = path.get(path.size() - 1);
        List<GraphEdge> onwards = graph.edges().stream().filter(edge -> edge.from().equals(last)).toList();
        if (onwards.isEmpty()) {
            paths.add(List.copyOf(path));
        }
        for (GraphEdge edge : onwards) {
            path.add(edge.to());
            extend(graph, path, paths);
            path.remove(path.size() - 1);
        }
    }

    private static long length(List<String> path, Map<String, Integer> minutes) {
        return path.stream().mapToLong(minutes::get).sum();
    }
}
