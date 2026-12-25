package com.questengine;

import org.springframework.jdbc.core.simple.JdbcClient;

/** Clearing the database between tests. */
public final class TestData {

    private TestData() {
    }

    /**
     * Empties the roadmaps and everything that hangs from them, the XP ledger among it. The ledger refuses that, so its
     * triggers are off for this one statement. It runs as one transaction: a failure leaves them on.
     */
    public static void truncateRoadmaps(JdbcClient jdbc) {
        jdbc.sql("""
                DO $$ BEGIN
                    ALTER TABLE xp_ledger DISABLE TRIGGER USER;
                    TRUNCATE roadmaps CASCADE;
                    ALTER TABLE xp_ledger ENABLE TRIGGER USER;
                END $$
                """).update();
    }
}
