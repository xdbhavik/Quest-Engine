package com.questengine.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.gamification.XpReconciliation;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.config.ScheduledTaskHolder;

/** The job that compares XP totals with the ledger (task 1.9.5), against real PostgreSQL. */
@ExtendWith(OutputCaptureExtension.class)
class XpReconciliationIT extends ProgressApiTest {

    private static final String REPORT = "whose total differs from the ledger";

    @Autowired
    private XpReconciliation reconciliation;
    @Autowired
    private MeterRegistry meters;
    @Autowired
    private ScheduledTaskHolder scheduled;

    @BeforeEach
    void releaseTheLock() {
        // The row stays: ShedLock remembers that it has made it, and from then on only updates it.
        jdbc.sql("UPDATE shedlock SET lock_until = timezone('utc', now())").update();
    }

    @Test
    void totalsThatMatchTheLedgerAreNotReported(CapturedOutput output) throws Exception {
        earn();
        double before = mismatches();

        reconciliation.run();

        assertThat(mismatches()).isEqualTo(before);
        assertThat(output).doesNotContain(REPORT).contains("every total equal to its ledger");
    }

    @Test
    void accountsWithNoRowsAndNoXpAreNotReported(CapturedOutput output) throws Exception {
        signIn("ann");
        assertThat(count("xp_ledger")).isZero();
        double before = mismatches();

        reconciliation.run();

        assertThat(mismatches()).isEqualTo(before);
        assertThat(output).doesNotContain(REPORT);
    }

    @Test
    void eachMismatchIsReportedAndCountedAndNothingIsRepaired(CapturedOutput output) throws Exception {
        earn();
        signIn("bob");
        // One total beyond its ledger, and one with no ledger at all.
        jdbc.sql("UPDATE users SET total_xp = total_xp + 1 WHERE username = 'ann'").update();
        jdbc.sql("UPDATE users SET total_xp = 7 WHERE username = 'bob'").update();
        double before = mismatches();

        reconciliation.run();

        assertThat(mismatches()).isEqualTo(before + 2);
        assertThat(output).contains("ERROR", "2 account(s) " + REPORT);
        assertThat(jdbc.sql("SELECT total_xp FROM users WHERE username IN ('ann', 'bob') ORDER BY username")
                .query(Long.class).list()).containsExactly(7L, 7L);
        assertThat(count("xp_ledger")).isOne();
    }

    @Test
    void aSecondRunnerDoesNotRunWhileTheJobIsLocked() throws Exception {
        signIn("ann");
        jdbc.sql("UPDATE users SET total_xp = 5 WHERE username = 'ann'").update();
        double before = mismatches();

        reconciliation.run();
        reconciliation.run();

        assertThat(mismatches()).isEqualTo(before + 1);
        assertThat(jdbc.sql("SELECT name FROM shedlock WHERE lock_until > timezone('utc', now())")
                .query(String.class).list()).containsExactly("xp-reconciliation");
    }

    @Test
    void theJobIsOffInTests() {
        assertThat(scheduled.getScheduledTasks()).noneMatch(task -> task.toString().contains("XpReconciliation"));
    }

    /** ann completes the first node of a diamond, which earns 6 XP. */
    private void earn() throws Exception {
        Quest quest = diamond(signIn("ann"));
        quest.done("start", "a");
        quest.done("complete", "a");
    }

    private double mismatches() {
        return meters.get("quest_engine.xp.reconciliation.mismatches").counter().count();
    }
}
