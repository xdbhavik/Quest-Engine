package com.questengine.progress;

import com.questengine.blueprint.VersionAuthor;
import com.questengine.blueprint.VersionView;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Made-up versions for the pure rules. A node is named by a small number, which gives it a fixed key. */
final class Versions {

    private Versions() {
    }

    static UUID key(int number) {
        return new UUID(0, number);
    }

    static VersionView.NodeView node(int number, int minutes, boolean goal) {
        return new VersionView.NodeView(key(number), "Node " + number, null, 1, minutes, goal, null, 5, List.of(),
                List.of());
    }

    static VersionView.EdgeView edge(int from, int to) {
        return new VersionView.EdgeView(key(from), key(to));
    }

    static VersionView version(List<VersionView.NodeView> nodes, List<VersionView.EdgeView> edges) {
        return new VersionView(UUID.randomUUID(), 1, null, VersionAuthor.USER, Instant.EPOCH, nodes, edges);
    }
}
