package com.questengine.shared.error;

import java.io.IOException;

/**
 * Thrown while a body of undeclared length is read, once it passes its limit. It is an {@link IOException} because the
 * stream it comes from can throw nothing else, so whoever reads the body may wrap it.
 */
public class BodyTooLargeException extends IOException {

    public BodyTooLargeException() {
        super("The request body is over its size limit");
    }

    /** The answer to a request that is over its limit, however that was found. */
    public static ApiError error() {
        return new ApiError("PAYLOAD_TOO_LARGE", "The request is too large.");
    }

    public static boolean isCauseOf(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof BodyTooLargeException) {
                return true;
            }
        }
        return false;
    }
}
