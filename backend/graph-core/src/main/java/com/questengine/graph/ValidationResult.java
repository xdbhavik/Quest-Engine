package com.questengine.graph;

import java.util.List;

/** The outcome of validating a graph: its layers, or every reason it was refused. */
public sealed interface ValidationResult {

    record Valid(GraphLayers layers) implements ValidationResult {
    }

    record Invalid(List<GraphFailure> failures) implements ValidationResult {

        public Invalid {
            failures = List.copyOf(failures);
            if (failures.isEmpty()) {
                throw new IllegalArgumentException("An invalid result needs at least one failure");
            }
        }
    }
}
