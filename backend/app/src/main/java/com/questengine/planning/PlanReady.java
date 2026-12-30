package com.questengine.planning;

import java.time.Duration;

/**
 * A user can see the plan that they asked for.
 *
 * @param took since they asked
 */
record PlanReady(PlanOrigin origin, Duration took) {
}
