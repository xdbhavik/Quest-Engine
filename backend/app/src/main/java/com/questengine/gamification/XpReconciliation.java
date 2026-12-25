package com.questengine.gamification;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Compares every account's XP total with the sum of its ledger rows (task 1.9.5). A difference is reported and never
 * repaired: it means something wrote one without the other, and that has to be found first.
 */
@Component
public class XpReconciliation {

    private static final Logger log = LoggerFactory.getLogger(XpReconciliation.class);
    private static final int LOGGED_ACCOUNTS = 20;

    private record Mismatch(UUID userId, long total, long ledger) {
    }

    private final JdbcClient jdbc;
    private final Counter mismatches;

    private final Clock clock;
    private final AtomicLong lastSuccess = new AtomicLong();

    XpReconciliation(JdbcClient jdbc, MeterRegistry meters, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
        // 0 until a run on this instance finishes, so a run that never happens looks stale and not clean.
        Gauge.builder("quest_engine.xp.reconciliation.last.success.timestamp", lastSuccess, AtomicLong::get)
                .description("When the last reconciliation that finished ran, in seconds since 1970; 0 if none has")
                .baseUnit("seconds")
                .register(meters);
        // Registered at once, so that an alert has a series to watch before the first mismatch.
        this.mismatches = Counter.builder("quest_engine.xp.reconciliation.mismatches")
                .description("Accounts found with an XP total that differs from the ledger")
                .register(meters);
    }

    /** One statement, so that an award made while it runs is seen in both the total and the ledger, or in neither. */
    @Scheduled(cron = "${quest-engine.xp-reconciliation.cron}", zone = "UTC")
    @SchedulerLock(name = "xp-reconciliation", lockAtLeastFor = "PT1M")
    public void run() {
        List<Mismatch> found = jdbc.sql("""
                SELECT u.id, u.total_xp, coalesce(sum(x.amount), 0) AS ledger
                FROM users u LEFT JOIN xp_ledger x ON x.user_id = u.id
                GROUP BY u.id
                HAVING u.total_xp <> coalesce(sum(x.amount), 0)
                ORDER BY u.id
                """)
                .query((row, number) -> new Mismatch(row.getObject("id", UUID.class), row.getLong("total_xp"),
                        row.getLong("ledger")))
                .list();
        // The comparison finished, whatever it found. A query that throws never gets here.
        lastSuccess.set(clock.instant().getEpochSecond());
        if (found.isEmpty()) {
            log.info("XP reconciliation found every total equal to its ledger");
            return;
        }
        mismatches.increment(found.size());
        log.error("XP reconciliation found {} account(s) whose total differs from the ledger. First {}: {}",
                found.size(), Math.min(found.size(), LOGGED_ACCOUNTS),
                found.stream().limit(LOGGED_ACCOUNTS).toList());
    }
}
