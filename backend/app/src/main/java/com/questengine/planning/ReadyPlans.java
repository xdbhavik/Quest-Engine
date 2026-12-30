package com.questengine.planning;

import com.questengine.blueprint.CatalogService;
import com.questengine.blueprint.GeneratedPlans;
import com.questengine.identity.Learners;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Looks for a plan before one is generated: first in the catalog, then in the shared cache (task 2.2.5). It makes no job
 * and touches no allowance, so call it before either. Using a shared plan needs no consent and tells nobody.
 */
@Service
public class ReadyPlans {

    private final CatalogService catalog;
    private final PlanCache cache;
    private final CacheEvents events;
    private final GeneratedPlans plans;
    private final Learners learners;

    ReadyPlans(CatalogService catalog, PlanCache cache, CacheEvents events, GeneratedPlans plans, Learners learners) {
        this.catalog = catalog;
        this.cache = cache;
        this.events = events;
        this.plans = plans;
        this.learners = learners;
    }

    /**
     * A shared plan is copied into a new private roadmap in one transaction, with the log entry that says so. Each call
     * that finds one makes a copy, so a caller whose client may repeat a request must recognise the repeat. Locks are
     * taken in the order user, roadmap, cache entry; the roadmap here is new, so nobody waits for it.
     *
     * @param templateDeclined whether the user was shown the catalog's roadmap for this topic and wants another
     * @param newPlan          whether the user wants a plan of their own rather than a shared one
     * @param current          what a plan must have been made with to be served now. It is asked only once the catalog has
     *                         nothing, and throws while no plan may be served, so the catalog works all the same
     */
    @Transactional
    public ReadyPlan find(UUID userId, PlanRequest request, boolean templateDeclined, boolean newPlan,
            Supplier<PlanVersions> current) {
        learners.lock(userId);
        if (!templateDeclined && request.topic() != null) {
            Optional<UUID> template = catalog.matchingRoadmap(request.topic());
            if (template.isPresent()) {
                return new ReadyPlan.Template(template.get());
            }
        }
        PlanVersions versions = current.get();
        Optional<PlanCache.Cached> shared = newPlan ? Optional.empty() : ShareableRequest.screen(request).shareable()
                .flatMap(shareable -> cache.find(shareable, versions));
        if (shared.isEmpty()) {
            return new ReadyPlan.None();
        }
        // The title is what this user typed, not the topic as it is stored for everyone.
        GeneratedPlans.Saved copy = plans.saveCached(userId, request.topic(), shared.get().blueprint());
        events.record(shared.get().entryId(), CacheEvents.Kind.SERVED, null, copy.roadmapId());
        return new ReadyPlan.Copy(copy.roadmapId(), copy.versionId(), versions);
    }
}
