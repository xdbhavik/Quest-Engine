package com.questengine.gamification;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.PostgresContainer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;

/** With a schedule set, the job runs by itself and takes its lock. */
@SpringBootTest(properties = "quest-engine.xp-reconciliation.cron=* * * * * *")
@Import(PostgresContainer.class)
@DirtiesContext
class XpReconciliationScheduleIT {

    @Autowired
    private JdbcClient jdbc;

    @Test
    void theScheduleRunsTheJobUnderItsLock() throws InterruptedException {
        int locks = 0;
        for (int i = 0; i < 200 && locks == 0; i++) {
            Thread.sleep(50);
            locks = jdbc.sql("SELECT count(*) FROM shedlock WHERE name = 'xp-reconciliation'")
                    .query(Integer.class).single();
        }
        assertThat(locks).isOne();
    }
}
