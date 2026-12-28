package com.questengine.planning;

import java.util.UUID;
import org.slf4j.MDC;

/**
 * Puts the job ID on every log line written by this thread until closed (project plan, section 13), those of the handler
 * and of libraries too. Closing restores what was there before.
 */
final class JobLog implements AutoCloseable {

    static final String KEY = "jobId";

    private final String previous = MDC.get(KEY);

    private JobLog(UUID job) {
        MDC.put(KEY, job.toString());
    }

    static JobLog of(UUID job) {
        return new JobLog(job);
    }

    @Override
    public void close() {
        if (previous == null) {
            MDC.remove(KEY);
        } else {
            MDC.put(KEY, previous);
        }
    }
}
