package com.questengine.planning;

import java.time.Instant;
import java.util.UUID;

/**
 * A job as its owner sees it (project plan, section 11): where it is and what came of it. The input and the error
 * details stay on the server.
 *
 * @param message      why the request or the plan was not allowed, in the words of the safety policy. Null if it was
 * @param healthNotice what a plan about health must be shown with, in the words approved for it. Null for any other
 * @param previewState     what has become of the plan it made, or null if it made none. The plan itself is not here
 * @param previewExpiresAt until when it could be accepted, or null
 * @param enrollmentId     what accepting it started, or null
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
        String healthNotice,
        PreviewState previewState,
        Instant previewExpiresAt,
        UUID enrollmentId) {

    static JobResponse of(Job job, String message, String healthNotice, PreviewState previewState) {
        Preview preview = job.preview();
        return new JobResponse(job.id(), job.kind(), job.status(), job.attempts(), job.resultVersionId(),
                job.errorCode(), job.deadlineAt(), job.createdAt(), job.updatedAt(), message, healthNotice, previewState,
                preview == null ? null : preview.expiresAt(), preview == null ? null : preview.enrollmentId());
    }
}
