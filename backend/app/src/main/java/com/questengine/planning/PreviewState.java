package com.questengine.planning;

/** What has become of a plan that its owner may start. */
enum PreviewState {
    OPEN,
    ACCEPTED,
    REJECTED,
    /** Its time was up before the owner decided. */
    EXPIRED,
    /**
     * It was judged under another safety version than the one in force, or none is. It is worked out when it is read and
     * never stored, so that a policy that comes back opens the preview again.
     */
    OUTDATED
}
