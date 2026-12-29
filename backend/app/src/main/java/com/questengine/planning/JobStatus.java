package com.questengine.planning;

/** A job is queued, then running, and ends as succeeded or failed. A retry or a recovery puts it back in the queue. */
public enum JobStatus {
    QUEUED,
    RUNNING,
    SUCCEEDED,
    FAILED;

    boolean isFinished() {
        return this == SUCCEEDED || this == FAILED;
    }
}
