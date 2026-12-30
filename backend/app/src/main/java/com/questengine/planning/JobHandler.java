package com.questengine.planning;

/**
 * Does the work of one kind of job. A kind with no handler is never claimed. No transaction is open while it runs.
 *
 * <p>The thread is interrupted when the job is no longer this worker's, because the lease or the deadline has passed or
 * the instance is stopping. Whatever such a run returns is not recorded, so a handler must be safe to run again.
 *
 * <p>A handler makes its model calls through {@link ModelCalls}, each {@link ModelStep} once at most in a run and
 * without retries of its own. That keeps an attempt within what was reserved for it and reports what it used.
 */
public interface JobHandler {

    JobKind kind();

    /** Asked once, at startup. Without what it needs a handler takes no jobs, as if it did not exist. */
    default boolean enabled() {
        return true;
    }

    /** An exception counts as a failed attempt that may be tried again. */
    JobOutcome handle(Job job) throws Exception;
}
