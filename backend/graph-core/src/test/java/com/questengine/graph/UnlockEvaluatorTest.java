package com.questengine.graph;

import static com.questengine.graph.TestGraphs.goal;
import static com.questengine.graph.TestGraphs.graph;
import static com.questengine.graph.TestGraphs.node;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class UnlockEvaluatorTest {

    /** a and b are roots, c needs both, d needs c. */
    private static final SkillGraph GRAPH = graph(
            List.of(goal("d"), node("c"), node("b"), node("a")), "a>c", "b>c", "c>d");

    private static Set<String> eligible(Set<String> completed, Set<String> credited) {
        return UnlockEvaluator.eligible(GRAPH, completed, credited);
    }

    private static boolean holds(String key, Set<String> completed, Set<String> credited) {
        return UnlockEvaluator.prerequisitesHold(GRAPH, key, completed, credited);
    }

    @Test
    void onlyTheRootsAreOpenAtTheStart() {
        assertThat(eligible(Set.of(), Set.of())).containsExactly("a", "b");
        assertThat(holds("a", Set.of(), Set.of())).isTrue();
        assertThat(holds("c", Set.of(), Set.of())).isFalse();
    }

    @Test
    void oneOfSeveralPrerequisitesIsNotEnough() {
        assertThat(eligible(Set.of("a"), Set.of())).containsExactly("b");
        assertThat(holds("c", Set.of("a"), Set.of())).isFalse();
    }

    @Test
    void completingEveryPrerequisiteUnlocksANode() {
        assertThat(eligible(Set.of("a", "b"), Set.of())).containsExactly("c");
    }

    @Test
    void placementCreditCountsLikeCompletion() {
        assertThat(eligible(Set.of(), Set.of("a", "b"))).containsExactly("c");
        assertThat(eligible(Set.of("a"), Set.of("b"))).containsExactly("c");
    }

    @Test
    void creditFurtherOnOpensOnlyWhatFollowsIt() {
        assertThat(eligible(Set.of(), Set.of("c"))).containsExactly("a", "b", "d");
    }

    @Test
    void nothingIsLeftWhenEveryNodeIsDone() {
        assertThat(eligible(Set.of("a", "b", "c", "d"), Set.of())).isEmpty();
    }

    @Test
    void aReopenedNodeIsAvailableOnlyIfItsPrerequisitesHold() {
        assertThat(holds("c", Set.of("a", "b", "c"), Set.of())).isTrue();
        // b was reopened as well, so a reopened c is locked.
        assertThat(holds("c", Set.of("a", "c"), Set.of())).isFalse();
        assertThat(holds("a", Set.of(), Set.of())).isTrue();
    }

    @Test
    void unknownKeysInProgressAreIgnored() {
        assertThat(eligible(Set.of("gone"), Set.of("old"))).containsExactly("a", "b");
    }

    @Test
    void askingAboutAnUnknownNodeIsACallerBug() {
        assertThatThrownBy(() -> holds("gone", Set.of(), Set.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void invalidGraphsAreRefused() {
        SkillGraph cycle = graph(List.of(node("a"), node("b")), "a>b", "b>a");

        assertThatThrownBy(() -> UnlockEvaluator.eligible(cycle, Set.of(), Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UnlockEvaluator.prerequisitesHold(cycle, "a", Set.of(), Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theResultCannotBeChanged() {
        assertThatThrownBy(() -> eligible(Set.of(), Set.of()).clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
