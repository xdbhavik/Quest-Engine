package com.questengine.graph;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The validation gates of project plan section 6.1. */
public final class GraphValidator {

    private GraphValidator() {
    }

    public static ValidationResult validate(SkillGraph graph, GraphLimits limits) {
        Objects.requireNonNull(limits, "limits");
        Adjacency adjacency = Adjacency.of(graph);
        List<GraphFailure> failures = new ArrayList<>();

        for (List<String> cycle : adjacency.cycles()) {
            failures.add(new GraphFailure(GraphFailureCode.CYCLE, cycle,
                    "These nodes depend on each other in a cycle. Remove one of the links between them."));
        }

        return failures.isEmpty()
                ? new ValidationResult.Valid(GraphLayers.of(graph))
                : new ValidationResult.Invalid(failures);
    }
}
