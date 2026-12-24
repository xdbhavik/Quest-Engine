package com.questengine.blueprint;

/** What completing a node is worth (project plan, section 9.1). Only the server computes it. */
final class NodeXp {

    private NodeXp() {
    }

    static int of(int estimatedMinutes) {
        return Math.clamp(Math.round(estimatedMinutes / 5.0), 5, 100);
    }
}
