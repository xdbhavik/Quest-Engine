package com.questengine.planning;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * How long a model call may take (project plan, section 7): 60 seconds, but never so long that the job's deadline passes
 * before its result is saved. With too little time left, a call would cost money and be cut off.
 */
final class CallTime {

    private static final Duration LONGEST = Duration.ofSeconds(60);
    /** For checking and saving the answer. */
    private static final Duration AFTERWARDS = Duration.ofSeconds(10);
    private static final Duration WORTHWHILE = Duration.ofSeconds(20);

    private CallTime() {
    }

    /** Empty if no call should be made any more. */
    static Optional<Duration> before(Instant deadline, Instant now) {
        Duration left = Duration.between(now, deadline);
        if (left.compareTo(WORTHWHILE) < 0) {
            return Optional.empty();
        }
        Duration usable = left.minus(AFTERWARDS);
        return Optional.of(usable.compareTo(LONGEST) < 0 ? usable : LONGEST);
    }
}
