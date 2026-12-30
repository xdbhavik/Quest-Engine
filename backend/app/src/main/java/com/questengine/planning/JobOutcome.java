package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

/**
 * How one attempt at a job ended. An error code is a fixed name such as {@code INVALID_OUTPUT}; its details are stored
 * with the job, and must hold nothing the user typed. A code or details that could not be stored are replaced rather
 * than refused, so that they never cost another attempt.
 */
public sealed interface JobOutcome {

    /** The longest error code the job table takes. */
    int MAX_CODE_LENGTH = 64;

    /**
     * Writes a job's result. It runs inside the transaction that ends the job, and only if the job is still this
     * worker's, so the result and the status are committed together or not at all. It may run again after a database
     * failure, so it writes to the database and does nothing else.
     */
    interface ResultSave {

        /** The roadmap version it made, or null if it made none. */
        UUID save();
    }

    /**
     * What the safety review that allowed a plan is recorded as.
     *
     * @param healthNotice the approved words that the plan is always shown with if it is about health, or else null
     */
    record Reviewed(String safetyVersion, String healthNotice) {
        public Reviewed {
            Objects.requireNonNull(safetyVersion);
        }
    }

    /** The job is done. The save step is null if there is nothing to write, and the review if there was none. */
    record Succeeded(ResultSave result, Reviewed reviewed) implements JobOutcome {

        public Succeeded(ResultSave result) {
            this(result, null);
        }
    }

    /**
     * This attempt failed and another may work. The next one finds the details in {@link Job#retryErrors()}. The job
     * fails with this error if no attempt is left.
     *
     * @param delay how long the job is left alone before the next attempt, though never so long that its deadline leaves
     *              no time for one
     */
    record Retry(String errorCode, JsonNode errorDetails, Duration delay) implements JobOutcome {
        public Retry {
            errorCode = storableCode(errorCode);
            errorDetails = storableDetails(errorDetails);
            Objects.requireNonNull(delay);
        }

        /** At once. */
        public Retry(String errorCode, JsonNode errorDetails) {
            this(errorCode, errorDetails, Duration.ZERO);
        }
    }

    /** Another attempt would not help. */
    record Failed(String errorCode, JsonNode errorDetails) implements JobOutcome {
        public Failed {
            errorCode = storableCode(errorCode);
            errorDetails = storableDetails(errorDetails);
        }
    }

    private static String storableCode(String code) {
        Objects.requireNonNull(code);
        return code.length() > MAX_CODE_LENGTH || code.indexOf('\0') >= 0 ? "INVALID_ERROR_CODE" : code;
    }

    private static JsonNode storableDetails(JsonNode details) {
        return details != null && NulCharacters.in(details) ? null : details;
    }
}
