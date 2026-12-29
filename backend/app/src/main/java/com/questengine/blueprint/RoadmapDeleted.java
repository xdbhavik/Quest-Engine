package com.questengine.blueprint;

import java.util.UUID;

/**
 * An owner deleted this roadmap. Its row stays, so no foreign key acts on it. Published in the transaction that deletes
 * it, while the roadmap is locked, so a listener can drop its own links to it in that same transaction.
 */
public record RoadmapDeleted(UUID roadmapId) {
}
