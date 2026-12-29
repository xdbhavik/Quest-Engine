package com.questengine.planning;

/** Whose key pays for a job's model calls. It is stored with the job and never changes. */
public enum KeySource {
    /** Ours, against the user's allowance and our spend limit. */
    OURS,
    /** The key that the job's user has saved. Ours never stands in for it. */
    OWN
}
