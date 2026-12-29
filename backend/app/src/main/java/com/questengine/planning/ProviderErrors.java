package com.questengine.planning;

import com.fasterxml.jackson.core.JacksonException;
import com.questengine.planning.ModelAnswer.Problem;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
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

        private final transient Problem problem;

        private StatusException(int status, Problem problem) {
            super("The provider answered " + status);
            this.problem = problem;
        }
    }

    @Override
    public boolean hasError(ClientHttpResponse response) throws IOException {
        // A redirect too: following one could take the key to another host.
        return !response.getStatusCode().is2xxSuccessful();
    }

    @Override
    public void handleError(URI url, HttpMethod method, ClientHttpResponse response) throws IOException {
        int status = response.getStatusCode().value();
        // OpenAI says 429 both when it is busy and when the account has run out of money.
        boolean noCredit = status == 429 && new String(response.getBody().readNBytes(READ), StandardCharsets.UTF_8)
                .contains("insufficient_quota");
        throw new StatusException(status, noCredit ? Problem.MODEL_NO_CREDIT : of(status));
    }

    private static Problem of(int status) {
        if (status >= 500) {
            return Problem.MODEL_ERROR;
        }
        return switch (status) {
            case 401, 403 -> Problem.MODEL_KEY_REFUSED;
            case 402 -> Problem.MODEL_NO_CREDIT;
            case 408 -> Problem.MODEL_TIMEOUT;
            case 429 -> Problem.MODEL_BUSY;
            default -> Problem.MODEL_REQUEST_REFUSED;
        };
    }

    /** The same for whatever a call threw. */
    static Problem of(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof StatusException status) {
                return status.problem;
            }
            if (cause instanceof JacksonException) {
                return Problem.MODEL_ANSWER_UNREADABLE;
            }
            if (cause instanceof HttpTimeoutException) {
                return Problem.MODEL_TIMEOUT;
            }
            if (cause instanceof IOException) {
                return Problem.MODEL_UNREACHABLE;
            }
        }
        // Such as an answer of another content type, or a part missing that the library relies on.
        return Problem.MODEL_ANSWER_UNREADABLE;
    }
}
