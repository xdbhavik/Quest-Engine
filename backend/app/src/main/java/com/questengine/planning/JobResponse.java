package com.questengine.planning;

import java.time.Instant;
import java.util.UUID;

/**
 * A job as its owner sees it (project plan, section 11): where it is and what came of it. The input and the error
 * details stay on the server.
 *
 * @param message      why the request or the plan was not allowed, in the words of the safety policy. Null if it was
 * @param healthNotice what a plan about health must be shown with, in the words approved for it. Null for any other
 */
record JobResponse(
        UUID id,
        JobKind kind,
        JobStatus status,
        int attempts,
        UUID resultVersionId,
        String errorCode,
        Instant deadlineAt,
        Instant createdAt,
        Instant updatedAt,
        String message,
        String healthNotice) {

    static JobResponse of(Job job, String message, String healthNotice) {
        return new JobResponse(job.id(), job.kind(), job.status(), job.attempts(), job.resultVersionId(),
                job.errorCode(), job.deadlineAt(), job.createdAt(), job.updatedAt(), message, healthNotice);
    }
}
