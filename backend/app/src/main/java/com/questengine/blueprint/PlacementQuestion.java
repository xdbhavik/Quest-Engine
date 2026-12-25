package com.questengine.blueprint;

import java.util.UUID;

/** A node that may be credited from a starting level upwards, and the question that confirms it (decision C3). */
public record PlacementQuestion(UUID nodeKey, StartingLevel from, String question) {
}
