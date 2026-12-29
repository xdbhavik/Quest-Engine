package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;

/**
 * One piece of planning work as it is stored. The input is the user's own words, so it is left out of
 * {@link #toString()} and never logged.
 *
 * @param retryErrors what was wrong with an earlier attempt's draft, or null. It holds nothing a model or a user wrote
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
        JsonNode retryErrors,
        UUID leaseOwner,
        Instant deadlineAt,
        Instant createdAt,
        Instant updatedAt) {

    @Override
    public String toString() {
        return "Job[id=" + id + ", kind=" + kind + ", model=" + model + ", status=" + status + ", attempts=" + attempts + "]";
    }
}
