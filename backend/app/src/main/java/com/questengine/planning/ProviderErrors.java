package com.questengine.planning;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.questengine.planning.ModelAnswer.NotAnswered;
import com.questengine.planning.ModelAnswer.Problem;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.ResponseErrorHandler;

/**
 * Says what went wrong from the HTTP status. The library's own handler calls every 4xx permanent, 429 included, and puts
 * the provider's text in its message; this one drops the text.
 */
final class ProviderErrors implements ResponseErrorHandler {

    /** Enough of an error to find its code in. */
    private static final int READ = 8192;

    /** The provider answered with anything but success. */
    static final class StatusException extends RuntimeException {

        private final transient NotAnswered answer;

        private StatusException(int status, NotAnswered answer) {
            super("The provider answered " + status);
            this.answer = answer;
        }
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    /** OpenRouter's words for a request that a filter stopped, and the fields that come with one. */
    private static final Set<String> FILTERED = Set.of("content_policy_violation", "refusal");
    private static final List<String> FILTER_FIELDS = List.of("reasons", "flagged_input", "patterns");

    private final AiProvider provider;

    ProviderErrors(AiProvider provider) {
        this.provider = provider;
    }

    @Override
    public boolean hasError(ClientHttpResponse response) throws IOException {
        // A redirect too: following one could take the key to another host.
        return !response.getStatusCode().is2xxSuccessful();
    }

    @Override
    public void handleError(URI url, HttpMethod method, ClientHttpResponse response) throws IOException {
        int status = response.getStatusCode().value();
        throw new StatusException(status, switch (status) {
            // OpenAI says so both when it is busy and when the account has run out of money.
            case 429 -> new String(response.getBody().readNBytes(READ), StandardCharsets.UTF_8)
                    .contains("insufficient_quota") ? unheard(Problem.MODEL_NO_CREDIT)
                    : new NotAnswered(Problem.MODEL_BUSY, true, retryAfter(response.getHeaders()));
            case 403 -> provider == AiProvider.OPENROUTER ? forbidden(json(response)) : unheard(of(status));
            case 401, 402 -> unheard(of(status));
            // Google calls a wrong key a bad request.
            case 400 -> provider == AiProvider.GEMINI
                    && json(response).findValuesAsText("reason").contains("API_KEY_INVALID")
                    ? unheard(Problem.MODEL_KEY_REFUSED) : new NotAnswered(of(status));
            // The model may have been at work until then.
            default -> new NotAnswered(of(status), false, retryAfter(response.getHeaders()));
        });
    }

    private static NotAnswered unheard(Problem problem) {
        return new NotAnswered(problem, true, null);
    }

    /**
     * In seconds, or a date, which is taken from the provider's own date: clocks may differ. Null without one that
     * can be read.
     */
    private static Duration retryAfter(HttpHeaders headers) {
        String value = headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (value == null) {
            return null;
        }
        if (value.matches("[0-9]{1,9}")) {
            return Duration.ofSeconds(Long.parseLong(value));
        }
        try {
            long until = headers.getFirstDate(HttpHeaders.RETRY_AFTER);
            long now = headers.getDate();
            return until < 0 || now < 0 || until < now ? null : Duration.ofMillis(until - now);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /**
     * OpenRouter's documentation gives three meanings to a 403: a filter stopped the request, a budget is used up, or
     * the key has no permission. Only fields are looked at, since the text can repeat the request. A 403 that says none
     * of this, such as one for a region, or that cannot be read, blames no key and may have cost something.
     */
    private static NotAnswered forbidden(JsonNode body) {
        JsonNode about = body.path("error").path("metadata");
        if (about.has("limit_source")) {
            return unheard(Problem.MODEL_NO_CREDIT);
        }
        if (FILTERED.contains(about.path("error_type").asText())) {
            // It can be the answer that was stopped, and then the model did its work.
            return new NotAnswered(Problem.MODEL_REQUEST_REFUSED);
        }
        if (FILTER_FIELDS.stream().anyMatch(about::has)) {
            return unheard(Problem.MODEL_REQUEST_REFUSED);
        }
        return about.path("error_type").asText().equals("permission_denied") ? unheard(Problem.MODEL_KEY_REFUSED)
                : new NotAnswered(Problem.MODEL_REQUEST_REFUSED);
    }

    private static JsonNode json(ClientHttpResponse response) throws IOException {
        byte[] body = response.getBody().readNBytes(READ);
        try {
            return JSON.readTree(body);
        } catch (JacksonException ex) {
            return MissingNode.getInstance();
        }
    }

    private static Problem of(int status) {
        if (status >= 500) {
            return Problem.MODEL_ERROR;
        }
        return switch (status) {
            case 401, 403 -> Problem.MODEL_KEY_REFUSED;
            case 402 -> Problem.MODEL_NO_CREDIT;
            case 408 -> Problem.MODEL_TIMEOUT;
            default -> Problem.MODEL_REQUEST_REFUSED;
        };
    }

    /** The same for whatever a call threw. */
    static NotAnswered of(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof StatusException status) {
                return status.answer;
            }
            if (cause instanceof JacksonException) {
                return new NotAnswered(Problem.MODEL_ANSWER_UNREADABLE);
            }
            if (cause instanceof ConnectException || cause instanceof HttpConnectTimeoutException) {
                // There was no connection, so nothing was sent.
                return unheard(Problem.MODEL_UNREACHABLE);
            }
            if (cause instanceof HttpTimeoutException) {
                return new NotAnswered(Problem.MODEL_TIMEOUT);
            }
            if (cause instanceof IOException) {
                return new NotAnswered(Problem.MODEL_UNREACHABLE);
            }
        }
        // Such as an answer of another content type, or a part missing that the library relies on.
        return new NotAnswered(Problem.MODEL_ANSWER_UNREADABLE);
    }
}
