package com.questengine.planning;

import com.questengine.blueprint.RoadmapVersions;
import com.questengine.identity.CurrentUser;
import com.questengine.identity.Learners;
import com.questengine.shared.error.ApiException;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reports of plans that came from the shared cache (task 2.2.11). One report is enough to stop an entry being served.
 * What happens next is for an operator, who uses {@code docs/runbooks/plan-cache.md}.
 */
@Service
class CacheReports {

    private static final Logger log = LoggerFactory.getLogger(CacheReports.class);

    private final CurrentUser currentUser;
    private final Learners learners;
    private final RoadmapVersions roadmaps;
    private final CacheEvents events;
    private final PlanCache cache;

    CacheReports(CurrentUser currentUser, Learners learners, RoadmapVersions roadmaps, CacheEvents events,
            PlanCache cache) {
        this.currentUser = currentUser;
        this.learners = learners;
        this.roadmaps = roadmaps;
        this.events = events;
        this.cache = cache;
    }

    /**
     * Each copy counts once, so repeating a report changes nothing, also after the entry was restored. The copy itself
     * stays as it is. It may still be a preview, so nobody has to accept a plan to report it. Locks are taken in the
     * order user, roadmap, cache entry.
     *
     * @throws ApiException a 404 unless the roadmap is the caller's own, and a 409 if it did not come from the cache
     */
    @Transactional
    void report(UUID roadmapId) {
        learners.lock(currentUser.id());
        roadmaps.lockOwned(roadmapId);
        if (!events.wasServed(roadmapId)) {
            throw ApiException.conflict("Only a plan that was shared by another user can be reported.", Map.of());
        }
        events.recordReport(roadmapId).ifPresent(entry -> {
            if (cache.suspend(entry)) {
                log.warn("Plan cache entry {} was reported and is not served until an operator decides", entry);
            }
        });
    }
}
