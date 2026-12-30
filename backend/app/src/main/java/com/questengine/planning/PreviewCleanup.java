package com.questengine.planning;

import java.util.UUID;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes the plans that nobody accepted in time (task 2.6.4). Such a plan cannot be accepted whether or not this has
 * run. Running it twice, also at the same moment, deletes each once.
 */
@Component
class PreviewCleanup {

    private static final Logger log = LoggerFactory.getLogger(PreviewCleanup.class);

    private final JobStore store;
    private final PreviewService previews;

    PreviewCleanup(JobStore store, PreviewService previews) {
        this.store = store;
        this.previews = previews;
    }

    /** Each in a transaction of its own, so that one that cannot be deleted holds up no other. The next run tries again. */
    @Scheduled(cron = "${quest-engine.preview.cleanup-cron}", zone = "UTC")
    @SchedulerLock(name = "preview-cleanup", lockAtLeastFor = "PT1M")
    public void deleteOverdue() {
        int deleted = 0;
        for (UUID id : store.overduePreviews()) {
            try (JobLog ignored = JobLog.of(id)) {
                deleted += previews.expire(id) ? 1 : 0;
            } catch (RuntimeException ex) {
                // Only the type: a database message can repeat the row.
                log.error("Could not delete the preview of job {}: {}", id, ex.getClass().getName());
            }
        }
        log.info("Deleted {} previews that were not accepted in time", deleted);
    }
}
