package com.questengine.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.questengine.graph.DailyRanking.Candidate;
import com.questengine.graph.DailyRanking.Ranked;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;

class DailyRankingTest {

    private static final long SEED = Long.getLong("graph.seed", ThreadLocalRandom.current().nextLong());

    private static Candidate candidate(String key, int minutes, double weight, double urgency, boolean started) {
        return new Candidate(key, "e", minutes, weight, urgency, started);
    }

    private static List<String> keys(List<Ranked> ranked) {
        return ranked.stream().map(item -> item.candidate().nodeKey()).toList();
    }

    @Test
    void theScoreWeighsPathUrgencyAndBeingStarted() {
        List<Ranked> ranked = DailyRanking.rank(List.of(
                candidate("started", 10, 0, 0, true),
                candidate("urgent", 10, 0, 1, false),
                candidate("critical", 10, 1, 0, false),
                candidate("all", 10, 1, 1, true)));

        assertThat(keys(ranked)).containsExactly("all", "critical", "urgent", "started");
        assertThat(ranked).extracting(Ranked::score).containsExactly(6.0, 3.0, 2.0, 1.0);
    }

    @Test
    void tiesGoToFewerMinutesThenTheSmallerKeyThenTheSmallerEnrollment() {
        List<Ranked> ranked = DailyRanking.rank(List.of(
                new Candidate("b", "2", 20, 0.5, 0, false),
                new Candidate("c", "1", 10, 0.5, 0, false),
                new Candidate("b", "1", 20, 0.5, 0, false),
                new Candidate("a", "9", 20, 0.5, 0, false)));

        assertThat(ranked).extracting(item -> item.candidate().nodeKey() + item.candidate().enrollmentId())
                .containsExactly("c1", "a9", "b1", "b2");
    }

    @Test
    void roundingErrorDoesNotDecideTheOrder() {
        // Both are 0.7, but in doubles 3 x 0.1 + 2 x 0.2 comes out just above it, which would put b first.
        List<Ranked> ranked = DailyRanking.rank(List.of(
                candidate("b", 30, 0.1, 0.2, false),
                candidate("a", 30, 7.0 / 30, 0, false)));

        assertThat(keys(ranked)).containsExactly("a", "b");
        assertThat(ranked).extracting(Ranked::score).containsOnly(0.7);
    }

    @Test
    void anImpossibleCandidateIsRefused() {
        assertThatIllegalArgumentException().isThrownBy(() -> candidate("a", 0, 0, 0, false));
        assertThatIllegalArgumentException().isThrownBy(() -> candidate("a", 1, 1.1, 0, false));
        assertThatIllegalArgumentException().isThrownBy(() -> candidate("a", 1, 0, -0.1, false));
        assertThatIllegalArgumentException().isThrownBy(() -> candidate("a", 1, Double.NaN, 0, false));
    }

    @Test
    void theOrderNeverDependsOnTheOrderOfTheInput() {
        SplittableRandom random = new SplittableRandom(SEED);
        for (int run = 0; run < 200; run++) {
            List<Candidate> candidates = new ArrayList<>(randomCandidates(random));
            List<Ranked> expected = DailyRanking.rank(candidates);
            RandomGraphs.shuffle(candidates, random);

            assertThat(DailyRanking.rank(candidates)).as("-Dgraph.seed=" + SEED + " run " + run).isEqualTo(expected);
        }
    }

    /** Ranked in the order given: the weights fall as the list goes on. */
    private static List<Ranked> ranked(int... minutes) {
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < minutes.length; i++) {
            candidates.add(candidate("n" + i, minutes[i], 1 - i / 100.0, 0, false));
        }
        return DailyRanking.rank(candidates);
    }

    private static List<String> sessions(List<Ranked> ranked, int minutes) {
        return DailyRanking.fill(ranked, minutes).stream()
                .map(session -> session.ranked().candidate().nodeKey() + " " + session.minutes()
                        + (session.partial() ? " partial" : ""))
                .toList();
    }

    @Test
    void whatFitsIsTakenInOrderAndTheRestPassedOver() {
        assertThat(sessions(ranked(30, 50, 20), 50)).containsExactly("n0 30", "n2 20");
    }

    @Test
    void theHighestPassedOverNodeFillsWhatIsLeftAsAPartialSessionListedLast() {
        assertThat(sessions(ranked(90, 30, 80), 45)).containsExactly("n1 30", "n0 15 partial");
    }

    @Test
    void aNodeThatExactlyFitsIsNotPartial() {
        assertThat(sessions(ranked(45), 45)).containsExactly("n0 45");
        assertThat(sessions(ranked(46), 45)).containsExactly("n0 45 partial");
    }

    @Test
    void nothingIsOfferedWithoutMinutesOrWork() {
        assertThat(sessions(ranked(30), 0)).isEmpty();
        assertThat(sessions(List.of(), 60)).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> DailyRanking.fill(List.of(), -1));
    }

    @Test
    void sessionsNeverExceedTheMinutesAndAtMostTheLastIsPartial() {
        SplittableRandom random = new SplittableRandom(SEED);
        for (int run = 0; run < 500; run++) {
            List<Ranked> ranked = DailyRanking.rank(randomCandidates(random));
            int minutes = random.nextInt(400);
            List<DailyRanking.Session> sessions = DailyRanking.fill(ranked, minutes);
            String replay = "-Dgraph.seed=" + SEED + " run " + run;

            int used = sessions.stream().mapToInt(DailyRanking.Session::minutes).sum();
            int wanted = ranked.stream().mapToInt(item -> item.candidate().remainingMinutes()).sum();
            // Either the minutes are all used, or all the work is in.
            assertThat(used).as(replay).isEqualTo(Math.min(minutes, wanted));
            assertThat(sessions).as(replay).extracting(DailyRanking.Session::ranked).doesNotHaveDuplicates();
            for (int i = 0; i < sessions.size(); i++) {
                DailyRanking.Session session = sessions.get(i);
                int needed = session.ranked().candidate().remainingMinutes();
                if (session.partial()) {
                    assertThat(i).as(replay).isEqualTo(sessions.size() - 1);
                    assertThat(session.minutes()).as(replay).isPositive().isLessThan(needed);
                } else {
                    assertThat(session.minutes()).as(replay).isEqualTo(needed);
                }
            }
        }
    }

    /** Few distinct values, so that ties are common. No two share both a key and an enrollment. */
    static List<Candidate> randomCandidates(SplittableRandom random) {
        List<Candidate> candidates = new ArrayList<>();
        int size = random.nextInt(60);
        for (int i = 0; i < size; i++) {
            candidates.add(new Candidate("n" + i / 3, "e" + i % 3, random.nextInt(1, 6) * 15,
                    random.nextInt(3) / 2.0, random.nextInt(3) / 2.0, random.nextBoolean()));
        }
        return candidates;
    }
}
