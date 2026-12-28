package com.questengine.planning;

import java.time.Instant;
import java.util.UUID;

/**
 * A job as its owner sees it (project plan, section 11): where it is and what came of it. The input and the error
 * details stay on the server.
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
        Instant updatedAt) {

    static JobResponse of(Job job) {
        return new JobResponse(job.id(), job.kind(), job.status(), job.attempts(), job.resultVersionId(),
                job.errorCode(), job.deadlineAt(), job.createdAt(), job.updatedAt());
    }
}
