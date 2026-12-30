package com.questengine.planning;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * How long users wait for a plan and what they do with it, for each place it can come from (task 2.6.5). Only what was
 * committed counts, and each plan once: a repeated request is not a new wait. A catalog match is the exception: it stores
 * nothing, so a repeat of it is counted again. The view {@code plan_outcomes} has the same
 * for each plan, and when its first node was completed.
 */
@Component
class PlanMetrics {

    private static final Set<PreviewState> DECISIONS = EnumSet.of(PreviewState.ACCEPTED, PreviewState.REJECTED,
            PreviewState.EXPIRED);

    private final Map<PlanOrigin, Timer> waits = new EnumMap<>(PlanOrigin.class);
    private final Map<PlanOrigin, Map<PreviewState, Counter>> decisions = new EnumMap<>(PlanOrigin.class);

    // All are registered at once, so that a rate can be drawn before the first plan.
    PlanMetrics(MeterRegistry meters) {
        for (PlanOrigin origin : PlanOrigin.values()) {
            waits.put(origin, Timer.builder("quest_engine.plan.preview.time")
                    .description("From asking for a plan to its preview, by where the plan came from")
                    .tag("source", origin.name())
                    // Buckets give p50 and p95, and can be summed across instances.
                    .publishPercentileHistogram()
                    .maximumExpectedValue(Duration.ofMinutes(5))
                    .register(meters));
        }
        // A roadmap from the catalog is no preview: it is started like any other.
        for (PlanOrigin origin : EnumSet.of(PlanOrigin.CACHED, PlanOrigin.GENERATED)) {
            Map<PreviewState, Counter> counters = new EnumMap<>(PreviewState.class);
            for (PreviewState decision : DECISIONS) {
                counters.put(decision, Counter.builder("quest_engine.plan.preview.decisions")
                        .description("Previews that were accepted, rejected or not decided in time")
                        .tag("source", origin.name())
                        .tag("decision", decision.name())
                        .register(meters));
            }
            decisions.put(origin, counters);
        }
    }

    @TransactionalEventListener
    void on(PlanReady plan) {
        waits.get(plan.origin()).record(plan.took());
    }

    @TransactionalEventListener
    void on(PreviewDecided preview) {
        decisions.get(preview.origin()).get(preview.decision()).increment();
    }
}
