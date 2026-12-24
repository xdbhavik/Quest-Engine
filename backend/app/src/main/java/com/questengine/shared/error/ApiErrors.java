package com.questengine.shared.error;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

final class ApiErrors {

    private ApiErrors() {
    }

    /** A generic envelope for failures that have no specific message. */
    static ApiError forStatus(HttpStatusCode code) {
        HttpStatus status = HttpStatus.resolve(code.value());
        if (status == null) {
            status = code.is4xxClientError() ? HttpStatus.BAD_REQUEST : HttpStatus.INTERNAL_SERVER_ERROR;
        }
        return switch (status) {
            case NOT_FOUND -> new ApiError("NOT_FOUND", "The requested resource was not found.");
            case INTERNAL_SERVER_ERROR ->
                    new ApiError("INTERNAL_ERROR", "Something went wrong. Quote the request ID if you report it.");
            default -> new ApiError(status.name(), status.getReasonPhrase() + ".");
        };
    }
}
