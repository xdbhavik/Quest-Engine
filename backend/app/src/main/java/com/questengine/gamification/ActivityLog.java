package com.questengine.gamification;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** What a learner did on each of their local days. It knows nothing of what was done: callers decide what counts. */
@Component
public class ActivityLog {

    private final JdbcClient jdbc;

    ActivityLog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Adds to the day's row, making it if this is the day's first. A day that has qualified stays qualified. The caller
     * makes sure that nothing is recorded twice.
     *
     * @param date           the date where the learner is
     * @param tasksCompleted how many tasks to add
     * @param xpEarned       how much XP to add
     * @param qualifying     whether this counts towards a streak
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID userId, LocalDate date, int tasksCompleted, int xpEarned, boolean qualifying) {
        jdbc.sql("""
                INSERT INTO daily_activity_log AS day (user_id, activity_date, tasks_completed, xp_earned, qualifying)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (user_id, activity_date) DO UPDATE SET
                    tasks_completed = day.tasks_completed + excluded.tasks_completed,
                    xp_earned = day.xp_earned + excluded.xp_earned,
                    qualifying = day.qualifying OR excluded.qualifying,
                    updated_at = now()
                """)
                .params(userId, date, tasksCompleted, xpEarned, qualifying)
                .update();
    }
}
