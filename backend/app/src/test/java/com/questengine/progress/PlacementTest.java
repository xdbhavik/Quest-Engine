package com.questengine.progress;

import static com.questengine.progress.Versions.edge;
import static com.questengine.progress.Versions.key;
import static com.questengine.progress.Versions.node;
import static com.questengine.progress.Versions.version;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import com.questengine.blueprint.PlacementQuestion;
import com.questengine.blueprint.StartingLevel;
import com.questengine.blueprint.VersionView;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PlacementTest {

    // 1 -> 2 -> 4 (goal), 3 -> 4.
    private final VersionView version = version(
            List.of(node(1, 30, false), node(2, 30, false), node(3, 30, false), node(4, 30, true)),
            List.of(edge(1, 2), edge(2, 4), edge(3, 4)));

    private final List<PlacementQuestion> questions = List.of(
            new PlacementQuestion(key(1), StartingLevel.INTERMEDIATE, "One?"),
            new PlacementQuestion(key(2), StartingLevel.ADVANCED, "Two?"),
            new PlacementQuestion(key(4), StartingLevel.BEGINNER, "Goal?"));

    @Test
    void rootsStartAvailableAndTheRestLocked() {
        assertThat(Placement.start(version, Set.of())).containsExactly(
                entry(key(1), NodeState.AVAILABLE), entry(key(2), NodeState.LOCKED),
                entry(key(3), NodeState.AVAILABLE), entry(key(4), NodeState.LOCKED));
    }

    @Test
    void creditUnlocksWhatComesAfterAndACreditedNodeHasNoState() {
        assertThat(Placement.start(version, Set.of(key(1)))).containsExactly(
                entry(key(2), NodeState.AVAILABLE), entry(key(3), NodeState.AVAILABLE),
                entry(key(4), NodeState.LOCKED));
    }

    @Test
    void everyPrerequisiteMustHold() {
        assertThat(Placement.start(version, Set.of(key(1), key(2))))
                .containsEntry(key(4), NodeState.LOCKED);
        assertThat(Placement.start(version, Set.of(key(1), key(2), key(3))))
                .containsExactly(entry(key(4), NodeState.AVAILABLE));
    }

    @Test
    void aLevelReachesItsOwnQuestionsAndThoseBelow() {
        assertThat(refused(StartingLevel.INTERMEDIATE, 1)).isEmpty();
        assertThat(refused(StartingLevel.ADVANCED, 1, 2)).isEmpty();
        assertThat(refused(StartingLevel.BEGINNER, 1)).containsExactly(key(1));
        assertThat(refused(StartingLevel.INTERMEDIATE, 1, 2)).containsExactly(key(2));
    }

    @Test
    void thePrerequisitesMustBeConfirmedToo() {
        assertThat(refused(StartingLevel.ADVANCED, 2)).containsExactly(key(2));
    }

    @Test
    void aNodeWithoutAQuestionAnUnknownKeyAndARequiredGoalAreRefused() {
        assertThat(refused(StartingLevel.ADVANCED, 3)).containsExactly(key(3));
        assertThat(refused(StartingLevel.ADVANCED, 9)).containsExactly(key(9));
        assertThat(refused(StartingLevel.ADVANCED, 1, 2, 3, 4)).containsExactly(key(3), key(4));
    }

    private Set<UUID> refused(StartingLevel level, int... numbers) {
        Set<UUID> confirmed = new LinkedHashSet<>();
        for (int number : numbers) {
            confirmed.add(key(number));
        }
        return Placement.refused(version, questions, level, confirmed);
    }
}
