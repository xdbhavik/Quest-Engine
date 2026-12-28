package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Objects;
import java.util.UUID;

/**
 * How one attempt at a job ended. An error code is a fixed name such as {@code INVALID_OUTPUT}; its details are stored
 * with the job, and must hold nothing the user typed.
 */
public sealed interface JobOutcome {

    /** The job is done. The result is the roadmap version it made, or null if it made none. */
    record Succeeded(UUID resultVersionId) implements JobOutcome {
    }

    /** This attempt failed and another may work. The job fails with this error if no attempt is left. */
    record Retry(String errorCode, JsonNode errorDetails) implements JobOutcome {
        public Retry {
            Objects.requireNonNull(errorCode);
        }
    }

    /** Another attempt would not help. */
    record Failed(String errorCode, JsonNode errorDetails) implements JobOutcome {
        public Failed {
            Objects.requireNonNull(errorCode);
        }
    }
}
