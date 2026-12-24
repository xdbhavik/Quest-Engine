package com.questengine.shared.error;

import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Maps every exception to the error envelope. Only expected messages reach the client. */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    private static final int MAX_FIELD_ERRORS = 100;

    @ExceptionHandler
    ResponseEntity<Object> handleApi(ApiException ex) {
        return respond(ex.status(), new HttpHeaders(), ex.error());
    }

    /** The security filters hand their refusals here, so they use the same envelope. */
    @ExceptionHandler
    ResponseEntity<Object> handleAuthentication(AuthenticationException ex) {
        return respond(HttpStatus.UNAUTHORIZED, new HttpHeaders(), ApiErrors.forStatus(HttpStatus.UNAUTHORIZED));
    }

    /** Covers a missing or wrong CSRF token as well as a missing role. */
    @ExceptionHandler
    ResponseEntity<Object> handleAccessDenied(AccessDeniedException ex) {
        return respond(HttpStatus.FORBIDDEN, new HttpHeaders(), ApiErrors.forStatus(HttpStatus.FORBIDDEN));
    }

    @ExceptionHandler
    ResponseEntity<Object> handleConstraintViolation(ConstraintViolationException ex) {
        return respond(HttpStatus.BAD_REQUEST, new HttpHeaders(), validationError(ex.getConstraintViolations().stream()
                .map(v -> fieldError(v.getPropertyPath().toString(), v.getMessage()))
                .toList()));
    }

    /** Other integrity failures are bugs, not conflicts, so they fall through to 500. */
    @ExceptionHandler({DuplicateKeyException.class, OptimisticLockingFailureException.class})
    ResponseEntity<Object> handleConflict(Exception ex) {
        log.warn("Request conflicted with stored data", ex);
        return respond(HttpStatus.CONFLICT, new HttpHeaders(),
                new ApiError("CONFLICT", "The request conflicts with the current state."));
    }

    @ExceptionHandler
    ResponseEntity<Object> handleUnexpected(Exception ex) {
        log.error("Unexpected error", ex);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, new HttpHeaders(),
                ApiErrors.forStatus(HttpStatus.INTERNAL_SERVER_ERROR));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return respond(status, headers, validationError(ex.getBindingResult().getAllErrors().stream()
                .map(e -> fieldError(e instanceof FieldError f ? f.getField() : e.getObjectName(),
                        e.getDefaultMessage()))
                .toList()));
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            return handleExceptionInternal(ex, null, headers, status, request);
        }
        return respond(status, headers, validationError(ex.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(e -> fieldError(fieldName(e, result.getMethodParameter().getParameterName()),
                                e.getDefaultMessage())))
                .toList()));
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (BodyTooLargeException.isCauseOf(ex)) {
            return respond(HttpStatus.PAYLOAD_TOO_LARGE, headers, BodyTooLargeException.error());
        }
        return respond(status, headers,
                new ApiError("MALFORMED_JSON", "The request body is missing or is not valid JSON for this endpoint."));
    }

    /** Every other Spring MVC exception ends here. The original message is logged, never returned. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            log.error("Request failed", ex);
        }
        return respond(status, headers, ApiErrors.forStatus(status));
    }

    private static ResponseEntity<Object> respond(HttpStatusCode status, HttpHeaders headers, ApiError error) {
        // A fixed content type skips negotiation, so a client asking for HTML still gets the envelope.
        return ResponseEntity.status(status).headers(headers).contentType(MediaType.APPLICATION_JSON).body(error);
    }

    /** A large body can be wrong in thousands of places, so only the first are listed. */
    private static ApiError validationError(List<Map<String, String>> fields) {
        return new ApiError("VALIDATION_FAILED", "Some fields are not valid.",
                Map.of("fields", fields.subList(0, Math.min(fields.size(), MAX_FIELD_ERRORS))));
    }

    private static Map<String, String> fieldError(String field, String message) {
        return Map.of("field", String.valueOf(field), "message", message == null ? "is not valid" : message);
    }

    private static String fieldName(MessageSourceResolvable error, String parameter) {
        return error instanceof FieldError f ? f.getField() : parameter;
    }
}
