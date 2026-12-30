package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;

/**
 * One piece of planning work as it is stored. The input is the user's own words, so it is left out of
 * {@link #toString()} and never logged.
 *
 * @param errorDetails  codes, positions and limits that say more about the error, or null. Never returned to a client
 * @param retryErrors   what was wrong with an earlier attempt's draft, or null. It holds nothing a model or a user wrote
 * @param safetyVersion the version of the safety review that allowed the plan, or null if none was saved
 * @param healthRelated whether any attempt found that the job is about health
 * @param healthNotice  what its plan is always shown with if it is, in the words that were approved when it was made
 * @param preview       the plan that is offered to the user, or null if the job made none
 */
public record Job(
        UUID id,
        UUID userId,
        JobKind kind,
        String model,
        KeySource keySource,
        JobStatus status,
        int attempts,
        JsonNode input,
        UUID resultVersionId,
        String errorCode,
        JsonNode errorDetails,
        JsonNode retryErrors,
        String safetyVersion,
        boolean healthRelated,
        String healthNotice,
        Preview preview,
        UUID leaseOwner,
        Instant deadlineAt,
        Instant createdAt,
        Instant updatedAt) {

    @Override
    public String toString() {
        return "Job[id=" + id + ", kind=" + kind + ", model=" + model + ", status=" + status + ", attempts=" + attempts + "]";
    }
}
