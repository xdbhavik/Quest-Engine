package com.questengine.planning;

/** How one attempt at a job ended, as its usage row says. */
enum AttemptOutcome {
    RUNNING,
    SUCCEEDED,
    /** The work failed, whether or not another attempt follows. */
    FAILED,
    /** The job passed its deadline during the attempt. */
    TIMED_OUT,
    /** The worker was not heard from again. */
    LEASE_EXPIRED,
    /** The instance stopped. */
    INTERRUPTED
}
