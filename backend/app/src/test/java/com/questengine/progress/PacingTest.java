package com.questengine.progress;

import static com.questengine.progress.Versions.edge;
import static com.questengine.progress.Versions.key;
import static com.questengine.progress.Versions.node;
import static com.questengine.progress.Versions.version;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.blueprint.VersionView;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PacingTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 10);

    // 3 -> 2 (goal, 90 minutes in all), 1 -> 4 (goal, 150 minutes in all).
    private final VersionView version = version(
            List.of(node(4, 90, true), node(3, 60, false), node(2, 30, true), node(1, 60, false)),
            List.of(edge(3, 2), edge(1, 4)));

    @Test
    void withoutATargetThereIsAFinishDateAndNothingElseToReport() {
        Pacing.Pace pace = Pacing.of(version, Set.of(), Set.of(), TODAY, null, 60, 120);

        assertThat(pace.dailyMinutes()).isEqualTo(60);
        assertThat(pace.requiredMinutes()).isEqualTo(240);
        assertThat(pace.availableMinutes()).isNull();
        assertThat(pace.shortfallMinutes()).isZero();
        assertThat(pace.finishDate()).isEqualTo(TODAY.plusDays(3));
        assertThat(pace.earliestDate()).isNull();
        assertThat(pace.goalsThatFit()).isEmpty();
    }

    @Test
    void workIsLaidOutByLevelThenKey() {
        assertThat(Pacing.of(version, Set.of(), Set.of(), TODAY, null, 60, 60).schedule()).containsExactly(
                new Pacing.Step(key(1), TODAY), new Pacing.Step(key(3), TODAY.plusDays(1)),
                new Pacing.Step(key(2), TODAY.plusDays(2)), new Pacing.Step(key(4), TODAY.plusDays(3)));
    }

    @Test
    void theLowerOfTheTwoBudgetsCounts() {
        assertThat(Pacing.of(version, Set.of(), Set.of(), TODAY, null, 240, 30).dailyMinutes()).isEqualTo(30);
        assertThat(Pacing.of(version, Set.of(), Set.of(), TODAY, null, 30, 240).dailyMinutes()).isEqualTo(30);
    }

    @Test
    void todayAndTheTargetDateAreBothWorkDays() {
        Pacing.Pace fits = Pacing.of(version, Set.of(), Set.of(), TODAY, TODAY.plusDays(3), 60, 60);

        assertThat(fits.availableMinutes()).isEqualTo(240);
        assertThat(fits.shortfallMinutes()).isZero();
        assertThat(fits.earliestDate()).isNull();
        assertThat(fits.goalsThatFit()).isEmpty();
    }

    @Test
    void aShortfallOffersALaterDateOrTheGoalsThatFitAlone() {
        Pacing.Pace pace = Pacing.of(version, Set.of(), Set.of(), TODAY, TODAY.plusDays(1), 60, 60);

        assertThat(pace.availableMinutes()).isEqualTo(120);
        assertThat(pace.shortfallMinutes()).isEqualTo(120);
        assertThat(pace.earliestDate()).isEqualTo(TODAY.plusDays(3));
        assertThat(pace.goalsThatFit()).containsExactly(key(2));
        assertThat(pace.schedule()).hasSize(4);
        assertThat(Pacing.of(version, Set.of(), Set.of(), TODAY, pace.earliestDate(), 60, 60).shortfallMinutes())
                .isZero();
    }

    @Test
    void aTargetInThePastLeavesNoTime() {
        Pacing.Pace pace = Pacing.of(version, Set.of(), Set.of(), TODAY, TODAY.minusDays(5), 60, 60);

        assertThat(pace.availableMinutes()).isZero();
        assertThat(pace.shortfallMinutes()).isEqualTo(240);
        assertThat(pace.goalsThatFit()).isEmpty();
    }

    @Test
    void noDateIsOfferedBeyondTheFurthestAllowedTarget() {
        LocalDate latest = TODAY.plusYears(EnrollmentService.MAX_TARGET_YEARS);
        int lastDay = Math.toIntExact(ChronoUnit.DAYS.between(TODAY, latest)) + 1;

        Pacing.Pace within = Pacing.of(version(List.of(node(1, lastDay, true)), List.of()), Set.of(), Set.of(), TODAY,
                TODAY, 1, 1);
        Pacing.Pace beyond = Pacing.of(version(List.of(node(1, lastDay + 1, true)), List.of()), Set.of(), Set.of(),
                TODAY, TODAY, 1, 1);

        assertThat(within.earliestDate()).isEqualTo(latest);
        assertThat(beyond.earliestDate()).isNull();
        assertThat(beyond.finishDate()).isEqualTo(latest.plusDays(1));
        assertThat(beyond.shortfallMinutes()).isEqualTo(lastDay);
    }

    @Test
    void doneNodesTakeNoTime() {
        Pacing.Pace pace = Pacing.of(version, Set.of(key(1), key(3)), Set.of(), TODAY, TODAY, 60, 60);

        assertThat(pace.requiredMinutes()).isEqualTo(120);
        assertThat(pace.schedule()).extracting(Pacing.Step::nodeKey).containsExactly(key(2), key(4));
        assertThat(pace.goalsThatFit()).containsExactly(key(2));
    }

    @Test
    void tickedItemsReduceTheWorkLeftButNeverBelowAMinute() {
        VersionView listed = version(List.of(
                new VersionView.NodeView(key(1), "Listed", null, 1, 60, true, null, 5,
                        List.of(new VersionView.ChecklistView(key(11), "Read", 25),
                                new VersionView.ChecklistView(key(12), "Practise", 90)),
                        List.of())), List.of());

        assertThat(Pacing.of(listed, Set.of(), Set.of(key(11)), TODAY, TODAY, 20, 20).requiredMinutes()).isEqualTo(35);
        assertThat(Pacing.of(listed, Set.of(), Set.of(key(11)), TODAY, TODAY, 20, 20).shortfallMinutes())
                .isEqualTo(15);
        Pacing.Pace over = Pacing.of(listed, Set.of(), Set.of(key(12)), TODAY, TODAY, 20, 20);
        assertThat(over.requiredMinutes()).isEqualTo(1);
        assertThat(over.goalsThatFit()).isEmpty();
        assertThat(over.shortfallMinutes()).isZero();
    }

    @Test
    void urgencyIsTheWorkRequiredOverTheTimeThereIs() {
        assertThat(Pacing.of(version, Set.of(), Set.of(), TODAY, null, 60, 60).urgency()).isZero();
        assertThat(Pacing.of(version, Set.of(), Set.of(), TODAY, TODAY.plusDays(7), 60, 60).urgency()).isEqualTo(0.5);
        assertThat(Pacing.of(version, Set.of(), Set.of(), TODAY, TODAY.plusDays(1), 60, 60).urgency()).isEqualTo(1);
        assertThat(Pacing.of(version, Set.of(), Set.of(), TODAY, TODAY.minusDays(1), 60, 60).urgency()).isEqualTo(1);
        assertThat(Pacing.of(version, Set.of(key(1), key(2), key(3), key(4)), Set.of(), TODAY, TODAY.minusDays(1), 60,
                60).urgency()).isZero();
    }

    @Test
    void withNothingLeftTheFinishIsToday() {
        Pacing.Pace pace = Pacing.of(version, Set.of(key(1), key(2), key(3), key(4)), Set.of(), TODAY,
                TODAY.minusDays(1), 60, 60);

        assertThat(pace.requiredMinutes()).isZero();
        assertThat(pace.shortfallMinutes()).isZero();
        assertThat(pace.finishDate()).isEqualTo(TODAY);
        assertThat(pace.schedule()).isEmpty();
    }
}
