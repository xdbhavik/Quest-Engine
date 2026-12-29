package com.questengine.planning;

import java.time.Duration;

/** What came of a model call. Nothing the provider said about an error is kept, since it can repeat the request. */
sealed interface ModelAnswer {

    /** Why the model stopped. */
    enum Finish {
        COMPLETE,
        /** It ran into the limit on its output. */
        TRUNCATED,
        /** It declined, or a filter took the answer away. */
        REFUSED,
        /** No reason, or one that this version does not know. */
        UNKNOWN
    }

    /** @param output everything the model wrote, reasoning included */
    record Tokens(int input, int output) {
    }

    /** @param tokens null if the provider did not say */
    record Answered(Finish finish, String text, Tokens tokens) implements ModelAnswer {

        @Override
        public String toString() {
            return "Answered[finish=" + finish + ", tokens=" + tokens + "]";
        }
    }

    /**
     * @param unheard    whether the provider certainly did no work: it turned the request away, or never got it. That
     *                   costs nothing
     * @param retryAfter how long the provider asked to be left alone, or null
     */
    record NotAnswered(Problem problem, boolean unheard, Duration retryAfter) implements ModelAnswer {

        /** It may have done work. */
        NotAnswered(Problem problem) {
            this(problem, false, null);
        }
    }

    /** Why there is no answer. The names are stored with a job, and its owner sees them. */
    enum Problem {
        MODEL_BUSY(true),
        MODEL_ERROR(true),
        MODEL_TIMEOUT(true),
        MODEL_UNREACHABLE(true),
        /** The provider answered, but not with anything that can be read as an answer. */
        MODEL_ANSWER_UNREADABLE(true),
        MODEL_KEY_REFUSED(false),
        MODEL_NO_CREDIT(false),
        MODEL_REQUEST_REFUSED(false);

        private final boolean mayPass;

        Problem(boolean mayPass) {
            this.mayPass = mayPass;
        }

        /** Whether another attempt can help. */
        boolean mayPass() {
            return mayPass;
        }

        /** Whether another attempt can help only after a while. */
        boolean needsTime() {
            return mayPass && this != MODEL_ANSWER_UNREADABLE;
        }
    }
}
