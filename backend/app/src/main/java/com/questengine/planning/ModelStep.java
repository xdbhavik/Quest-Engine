package com.questengine.planning;

/** The model calls that one attempt at a plan may make, each once at most and in this order. */
enum ModelStep {
    /** Is the request allowed, and is it about health? */
    REQUEST_CHECK,
    /** Write the draft. */
    DRAFT,
    /** The same questions about the draft. */
    DRAFT_CHECK
}
