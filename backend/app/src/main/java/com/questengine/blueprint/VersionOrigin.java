package com.questengine.blueprint;

/** Where a version was copied from. Null for one that was made here. */
enum VersionOrigin {
    /** The shared plan cache. An edit of the copy is a new version without an origin. */
    CACHE
}
