package com.questengine.graph;

import java.util.Objects;

/**
 * One node of a skill graph, identified by its stable key.
 *
 * <p>Every prerequisite is mandatory in v1, so the only supported mode is {@value #ALL}. A missing mode means
 * {@value #ALL}. Any other value can be represented here, so that validation can refuse it.
 */
public record GraphNode(String key, int estimatedMinutes, boolean requiredGoal, String prerequisiteMode) {

    public static final String ALL = "ALL";

    public GraphNode {
        Objects.requireNonNull(key, "key");
        if (estimatedMinutes < 0) {
            throw new IllegalArgumentException("estimatedMinutes must not be negative");
        }
        prerequisiteMode = prerequisiteMode == null ? ALL : prerequisiteMode;
    }

    public GraphNode(String key, int estimatedMinutes, boolean requiredGoal) {
        this(key, estimatedMinutes, requiredGoal, ALL);
    }
}
