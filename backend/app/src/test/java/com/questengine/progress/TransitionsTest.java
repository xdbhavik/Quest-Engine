package com.questengine.progress;

import static com.questengine.progress.NodeState.AVAILABLE;
import static com.questengine.progress.NodeState.COMPLETED;
import static com.questengine.progress.NodeState.IN_PROGRESS;
import static com.questengine.progress.NodeState.LOCKED;
import static com.questengine.progress.Versions.edge;
import static com.questengine.progress.Versions.key;
import static com.questengine.progress.Versions.node;
import static com.questengine.progress.Versions.version;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.blueprint.VersionView;
import com.questengine.graph.SkillGraph;
import com.questengine.progress.Transitions.Action;
import com.questengine.progress.Transitions.Progress;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TransitionsTest {

    /** 1 leads to 2 and 3, which both lead to 4, which leads to 5. */
    private static final SkillGraph DIAMOND = Placement.graph(version(
            List.of(node(1, 30, false), node(2, 30, false), node(3, 30, false), node(4, 30, false),
                    node(5, 30, true)),
            List.of(edge(1, 2), edge(1, 3), edge(2, 4), edge(3, 4), edge(4, 5))));

    @ParameterizedTest(name = "{0} {1} holds={2} -> {3}")
    @CsvSource(nullValues = "-", value = {
        "START, -, true, -",
        "START, LOCKED, false, -",
        "START, AVAILABLE, true, IN_PROGRESS",
        "START, IN_PROGRESS, true, -",
        "START, COMPLETED, true, -",
        "ABANDON, -, true, -",
        "ABANDON, LOCKED, false, -",
        "ABANDON, AVAILABLE, true, -",
        "ABANDON, IN_PROGRESS, true, AVAILABLE",
        "ABANDON, IN_PROGRESS, false, LOCKED",
        "ABANDON, COMPLETED, true, -",
        "COMPLETE, -, true, -",
        "COMPLETE, LOCKED, false, -",
        "COMPLETE, AVAILABLE, true, -",
        "COMPLETE, IN_PROGRESS, true, COMPLETED",
        "COMPLETE, IN_PROGRESS, false, COMPLETED",
        "COMPLETE, COMPLETED, true, COMPLETED",
        "REOPEN, -, true, -",
        "REOPEN, LOCKED, false, -",
        "REOPEN, AVAILABLE, true, -",
        "REOPEN, IN_PROGRESS, true, -",
        "REOPEN, COMPLETED, true, AVAILABLE",
        "REOPEN, COMPLETED, false, LOCKED"})
    void everyStateAndAction(Action action, NodeState state, boolean holds, NodeState expected) {
        assertThat(Transitions.next(action, state, holds).orElse(null)).isEqualTo(expected);
    }

    @Test
    void aNodeWithTwoPrerequisitesUnlocksOnlyWhenBothAreDone() {
        Map<UUID, Progress> progress = progress(COMPLETED, COMPLETED, IN_PROGRESS, LOCKED, LOCKED);
        assertThat(settle(2, progress)).isEmpty();

        progress.put(key(3), at(COMPLETED));

        assertThat(settle(3, progress)).containsExactly(Map.entry(key(4), at(AVAILABLE)));
    }

    @Test
    void reopeningLocksWhatWasNotBegunAndFlagsWhatWas() {
        Map<UUID, Progress> progress = progress(AVAILABLE, COMPLETED, IN_PROGRESS, LOCKED, LOCKED);

        assertThat(settle(1, progress)).containsExactlyInAnyOrderEntriesOf(Map.of(
                key(2), new Progress(COMPLETED, true),
                key(3), new Progress(IN_PROGRESS, true)));

        Map<UUID, Progress> available = progress(AVAILABLE, AVAILABLE, AVAILABLE, LOCKED, LOCKED);
        assertThat(settle(1, available)).containsExactlyInAnyOrderEntriesOf(Map.of(
                key(2), at(LOCKED), key(3), at(LOCKED)));
    }

    @Test
    void onlyDirectSuccessorsAreTouched() {
        Map<UUID, Progress> progress = progress(COMPLETED, AVAILABLE, COMPLETED, COMPLETED, COMPLETED);

        assertThat(settle(2, progress)).containsExactly(Map.entry(key(4), new Progress(COMPLETED, true)));
    }

    @Test
    void completingThePrerequisiteAgainClearsTheFlag() {
        Map<UUID, Progress> progress = progress(COMPLETED, COMPLETED, COMPLETED, COMPLETED, LOCKED);
        progress.put(key(2), new Progress(COMPLETED, true));
        progress.put(key(3), new Progress(IN_PROGRESS, true));

        assertThat(settle(1, progress)).containsExactlyInAnyOrderEntriesOf(Map.of(
                key(2), at(COMPLETED), key(3), at(IN_PROGRESS)));
    }

    @Test
    void aCreditedPrerequisiteHoldsAndACreditedSuccessorNeverChanges() {
        Map<UUID, Progress> progress = progress(COMPLETED, COMPLETED, null, LOCKED, LOCKED);

        assertThat(Transitions.settle(DIAMOND, key(2), progress, Set.of(key(3))))
                .containsExactly(Map.entry(key(4), at(AVAILABLE)));
        assertThat(Transitions.settle(DIAMOND, key(1), progress, Set.of(key(3)))).isEmpty();
    }

    /**
     * Any series of allowed actions keeps every node consistent with its prerequisites, although only direct successors
     * are settled.
     */
    @Test
    void randomActionsOnRandomGraphsStayConsistent() {
        for (int seed = 0; seed < 200; seed++) {
            Random random = new Random(seed);
            int size = 2 + random.nextInt(9);
            List<VersionView.NodeView> nodes = new ArrayList<>();
            List<VersionView.EdgeView> edges = new ArrayList<>();
            for (int to = 1; to <= size; to++) {
                nodes.add(node(to, 30, to == size));
                for (int from = 1; from < to; from++) {
                    if (random.nextInt(3) == 0) {
                        edges.add(edge(from, to));
                    }
                }
            }
            VersionView version = version(nodes, edges);
            SkillGraph graph = Placement.graph(version);
            Set<UUID> credited = new LinkedHashSet<>();
            for (VersionView.NodeView node : nodes) {
                if (random.nextInt(4) == 0 && prerequisites(version, node.key()).stream()
                        .allMatch(credited::contains)) {
                    credited.add(node.key());
                }
            }
            Map<UUID, Progress> progress = new LinkedHashMap<>();
            Placement.start(version, credited).forEach((key, state) -> progress.put(key, at(state)));
            for (int step = 0; step < 100 && !progress.isEmpty(); step++) {
                UUID key = List.copyOf(progress.keySet()).get(random.nextInt(progress.size()));
                Action action = Action.values()[random.nextInt(Action.values().length)];
                NodeState before = progress.get(key).state();
                NodeState next = Transitions.next(action, before, holds(version, key, progress, credited))
                        .orElse(before);
                if (next == before) {
                    continue;
                }
                boolean keepsFlag = action == Action.COMPLETE && progress.get(key).prerequisiteReopened();
                progress.put(key, new Progress(next, keepsFlag));
                if (action == Action.COMPLETE || action == Action.REOPEN) {
                    progress.putAll(Transitions.settle(graph, key, progress, credited));
                }
                assertConsistent(version, progress, credited, seed);
            }
        }
    }

    private static void assertConsistent(VersionView version, Map<UUID, Progress> progress, Set<UUID> credited,
            int seed) {
        progress.forEach((key, node) -> {
            boolean holds = holds(version, key, progress, credited);
            Progress expected = switch (node.state()) {
                case LOCKED, AVAILABLE -> at(holds ? AVAILABLE : LOCKED);
                case IN_PROGRESS, COMPLETED -> new Progress(node.state(), !holds);
            };
            assertThat(node).as("seed %s, node %s", seed, key).isEqualTo(expected);
        });
    }

    private static List<UUID> prerequisites(VersionView version, UUID key) {
        return version.edges().stream()
                .filter(edge -> edge.to().equals(key))
                .map(VersionView.EdgeView::from)
                .toList();
    }

    private static boolean holds(VersionView version, UUID key, Map<UUID, Progress> progress, Set<UUID> credited) {
        return prerequisites(version, key).stream()
                .allMatch(before -> credited.contains(before) || progress.get(before).state() == COMPLETED);
    }

    private static Map<UUID, Progress> settle(int changed, Map<UUID, Progress> progress) {
        return Transitions.settle(DIAMOND, key(changed), progress, Set.of());
    }

    private static Progress at(NodeState state) {
        return new Progress(state, false);
    }

    /** The diamond's nodes 1 to 5 in these states. A null one has no progress. */
    private static Map<UUID, Progress> progress(NodeState... states) {
        Map<UUID, Progress> progress = new LinkedHashMap<>();
        for (int i = 0; i < states.length; i++) {
            if (states[i] != null) {
                progress.put(key(i + 1), at(states[i]));
            }
        }
        return progress;
    }
}
