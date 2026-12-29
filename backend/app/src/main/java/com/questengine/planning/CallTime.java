package com.questengine.planning;

import java.time.Duration;
import java.util.Optional;

/**
 * How long a model call may take (project plan, section 7): 60 seconds for a draft, but never so long that the job's
 * deadline passes before the draft is checked and saved. With too little time left for the rest of the attempt, a call
 * would only cost money.
 */
final class CallTime {

    private static final Duration LONGEST_DRAFT = Duration.ofSeconds(60);
    private static final Duration SHORTEST_DRAFT = Duration.ofSeconds(10);
    /** (P) */
    private static final Duration LONGEST_CHECK = Duration.ofSeconds(15);
    private static final Duration SHORTEST_CHECK = Duration.ofSeconds(5);
    /** For checking and saving the answer. */
    private static final Duration AFTERWARDS = Duration.ofSeconds(10);

    private static final Duration AFTER_DRAFT = LONGEST_CHECK.plus(AFTERWARDS);
    private static final Duration AFTER_REQUEST_CHECK = SHORTEST_DRAFT.plus(AFTER_DRAFT);

    /**
     * How long before its deadline a job that waits for its next attempt must be taken up again, with some time to spare
     * for a worker to come by.
     */
    static final Duration LAST_START = LONGEST_CHECK.plus(AFTER_REQUEST_CHECK).plusSeconds(5);

    private CallTime() {
    }

    /**
     * Empty if this call should not be made any more.
     *
     * @param left the time until the job's deadline, which only the database can tell
     */
    static Optional<Duration> within(ModelStep step, Duration left) {
        return switch (step) {
            case REQUEST_CHECK -> between(LONGEST_CHECK, LONGEST_CHECK, left.minus(AFTER_REQUEST_CHECK));
            case DRAFT -> between(SHORTEST_DRAFT, LONGEST_DRAFT, left.minus(AFTER_DRAFT));
            case DRAFT_CHECK -> between(SHORTEST_CHECK, LONGEST_CHECK, left.minus(AFTERWARDS));
        };
    }

    private static Optional<Duration> between(Duration shortest, Duration longest, Duration usable) {
        if (usable.compareTo(shortest) < 0) {
            return Optional.empty();
        }
        return Optional.of(usable.compareTo(longest) < 0 ? usable : longest);
    }
}
