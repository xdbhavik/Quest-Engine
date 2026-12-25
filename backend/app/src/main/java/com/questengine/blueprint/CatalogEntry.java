package com.questengine.blueprint;

import java.util.List;
import java.util.UUID;

/**
 * A listed goal and the roadmap for it, at its latest version (task 1.5.5). Nothing about approval, template names or
 * the system account is part of it.
 *
 * @param aliases          the other names of the goal
 * @param estimatedMinutes the estimates of all nodes together
 */
record CatalogEntry(
        String goal,
        List<String> aliases,
        UUID roadmapId,
        String title,
        String summary,
        int versionNo,
        int nodeCount,
        long estimatedMinutes) {
}
