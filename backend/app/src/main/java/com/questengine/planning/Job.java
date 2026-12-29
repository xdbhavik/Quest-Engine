package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;

/**
 * One piece of planning work as it is stored. The input is the user's own words, so it is left out of
 * {@link #toString()} and never logged.
 */
public record Job(
        UUID id,
        UUID userId,
        JobKind kind,
        String model,
        JobStatus status,
        int attempts,
        JsonNode input,
        UUID resultVersionId,
        String errorCode,
        UUID leaseOwner,
        Instant deadlineAt,
        Instant createdAt,
        Instant updatedAt) {

    @Override
    public String toString() {
        return "Job[id=" + id + ", kind=" + kind + ", model=" + model + ", status=" + status + ", attempts=" + attempts + "]";
    }
}
