package com.questengine.progress;

import static com.questengine.progress.Versions.key;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.blueprint.VersionView;
import com.questengine.progress.WorkMinutes.Counted;
import com.questengine.progress.WorkMinutes.CountedItem;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class WorkMinutesTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 10);
    private static final LocalDate YESTERDAY = TODAY.minusDays(1);

    private final VersionView.NodeView node = new VersionView.NodeView(key(1), "Node", null, 1, 60, true, null, 5,
            List.of(new VersionView.ChecklistView(key(11), "a", 20), new VersionView.ChecklistView(key(12), "b", 30),
                    new VersionView.ChecklistView(key(13), "c", 30)),
            List.of());

    private static long spent(LocalDate node, CountedItem... items) {
        return WorkMinutes.spent(new Counted(60, node, List.of(items)), TODAY);
    }

    @Test
    void whatIsLeftIsTheEstimateLessTickedItemsAndAtLeastOneMinute() {
        assertThat(WorkMinutes.remaining(node, Set.of())).isEqualTo(60);
        assertThat(WorkMinutes.remaining(node, Set.of(key(11), key(12)))).isEqualTo(10);
        assertThat(WorkMinutes.remaining(node, Set.of(key(11), key(12), key(13)))).isEqualTo(1);
    }

    @Test
    void aNodeCompletedTodayCostsItsEstimateWhateverWasTickedToday() {
        assertThat(spent(TODAY)).isEqualTo(60);
        assertThat(spent(TODAY, new CountedItem(TODAY, 20))).isEqualTo(60);
    }

    @Test
    void itemsTickedOnEarlierDaysAreNotSpentAgain() {
        assertThat(spent(TODAY, new CountedItem(YESTERDAY, 20))).isEqualTo(40);
        assertThat(spent(TODAY, new CountedItem(YESTERDAY, 80))).isZero();
    }

    @Test
    void anUncompletedNodeCostsTheItemsFirstTickedToday() {
        assertThat(spent(null)).isZero();
        assertThat(spent(null, new CountedItem(TODAY, 20), new CountedItem(YESTERDAY, 30))).isEqualTo(20);
    }

    @Test
    void itemsNeverCostMoreThanTheNodeHasLeft() {
        assertThat(spent(null, new CountedItem(TODAY, 90))).isEqualTo(60);
        assertThat(spent(null, new CountedItem(YESTERDAY, 50), new CountedItem(TODAY, 30))).isEqualTo(10);
    }

    @Test
    void aNodeCountedOnAnotherDayCostsNothingToday() {
        assertThat(spent(YESTERDAY, new CountedItem(TODAY, 20))).isZero();
        // A later date happens when the learner moves to an earlier timezone.
        assertThat(spent(TODAY.plusDays(1))).isZero();
    }
}
