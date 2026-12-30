package com.questengine.planning;

/** Where a plan that a user is offered came from. */
enum PlanOrigin {
    /** The catalog. There is no job and no preview, as such a roadmap is there for everyone. */
    CURATED,
    /** A copy from the shared cache. */
    CACHED,
    /** Written by a model for this request. */
    GENERATED
}
