package com.questengine.shared.error;

import java.util.Map;

/** The error envelope every endpoint under /api returns. */
public record ApiError(String code, String message, Map<String, Object> details) {

    public ApiError {
        details = details == null ? Map.of() : Map.copyOf(details);
    }

    public ApiError(String code, String message) {
        this(code, message, Map.of());
    }
}
