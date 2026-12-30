package com.questengine.planning;

import java.util.UUID;

/** What there already is for a request. Only {@link None} leads to a job, so only that may use generation allowance. */
public sealed interface ReadyPlan {

    /** The catalog has a roadmap for this topic. Nothing was copied: the user is shown it, and may decline it. */
    record Template(UUID roadmapId) implements ReadyPlan {
    }

    /**
     * The user now has a private copy of a shared plan, still hidden.
     *
     * @param versions what the plan was made and checked with
     */
    record Copy(UUID roadmapId, UUID versionId, PlanVersions versions) implements ReadyPlan {
    }

    record None() implements ReadyPlan {
    }
}
