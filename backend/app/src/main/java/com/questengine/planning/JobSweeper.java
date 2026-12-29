package com.questengine.planning;

import com.questengine.shared.config.QuestEngineProperties;
import java.util.UUID;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Ends jobs that are out of time and takes back those whose worker died (project plan, section 7). Both steps are
 * safe to run twice and against a worker that is finishing: whichever changes the row first wins.
 */
@Component
class JobSweeper {

    private static final Logger log = LoggerFactory.getLogger(JobSweeper.class);

    private final JobStore store;
    private final int maxAttempts;

    JobSweeper(JobStore store, QuestEngineProperties properties) {
        this.store = store;
        this.maxAttempts = properties.jobs().maxAttempts();
    }

    // The lock is short, so that an instance that dies while sweeping does not hold up recovery for long.
    @Scheduled(fixedDelayString = "${quest-engine.jobs.sweep}", initialDelayString = "${quest-engine.jobs.sweep}")
    @SchedulerLock(name = "job-sweeper", lockAtMostFor = "PT30S")
    public void sweep() {
        step("time out jobs", () -> store.timeOut()
                .forEach(job -> report(job.id(), "passed its deadline and failed")));
        step("take back jobs", () -> store.recover(maxAttempts)
                .forEach(job -> report(job.id(), "lost its worker and is now " + job.status())));
    }

    /** A step that fails is tried again by the next sweep, and does not keep the other from running. */
    private static void step(String what, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException ex) {
            log.error("Could not {}: {}", what, ex.getClass().getName());
        }
    }

    private static void report(UUID id, String what) {
        try (JobLog ignored = JobLog.of(id)) {
            log.warn("Job {} {}", id, what);
        }
    }
}
