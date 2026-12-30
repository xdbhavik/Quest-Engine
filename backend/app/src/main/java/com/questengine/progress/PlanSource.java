package com.questengine.progress;

/** Where the plan came from (project plan, section 7). */
enum PlanSource {
    CURATED,
    /** Made or edited by the learner, an edited copy of a shared plan included. */
    MANUAL,
    /** An unchanged copy from the shared plan cache. */
    CACHED,
    /** Written by a model for this learner, and not edited since. */
    GENERATED
}
