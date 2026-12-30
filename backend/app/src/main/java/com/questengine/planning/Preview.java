package com.questengine.planning;

import java.time.Instant;
import java.util.UUID;

/**
 * The preview that a job made, as it is stored.
 *
 * @param state        never {@code OUTDATED}. It may still be {@code OPEN} when its time is up
 * @param overdue      whether its time was up by the database clock when it was read, whatever its state
 * @param enrollmentId what accepting it started, or null
 */
record Preview(PlanOrigin origin, PreviewState state, Instant expiresAt, boolean overdue, UUID enrollmentId) {
}
