package com.questengine.planning;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Asks a provider whether it accepts a key, with one request that uses no tokens. It does not tell whether the account
 * has credit, or may use a certain model.
 */
@Component
class ProviderKeyCheck {

    enum Result {
        ACCEPTED,
        REFUSED,
        /** The provider could not be reached, or gave no clear answer. */
        UNKNOWN
    }

    private static final Logger log = LoggerFactory.getLogger(ProviderKeyCheck.class);
    private static final Duration LIMIT = Duration.ofSeconds(10);

    private final Function<AiProvider, String> addresses;
    private final Duration limit;

    @Autowired
    ProviderKeyCheck() {
        this(AiProvider::address, LIMIT);
    }

    /** For tests, which must not reach a provider. */
    ProviderKeyCheck(Function<AiProvider, String> addresses, Duration limit) {
        this.addresses = addresses;
        this.limit = limit;
    }

    /** Never throws for anything that the provider does or says, and never repeats it. */
    Result check(AiProvider provider, ProviderKey key) {
        try {
            int status = OneCall.within(limit,
                    // The body is not looked at: it can name the account, and a refusal can repeat the key.
                    http -> http.send(request(provider, key), BodyHandlers.discarding()).statusCode());
            log.info("{} answered {} to the check of a user's key", provider, status);
            return result(status);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return Result.UNKNOWN;
        } catch (TimeoutException ex) {
            log.warn("{} did not answer the check of a user's key in time", provider);
            return Result.UNKNOWN;
        } catch (ExecutionException ex) {
            // Only the type: a message can repeat the request.
            log.warn("A user's key could not be checked with {}: {}", provider, ex.getCause().getClass().getName());
            return Result.UNKNOWN;
        }
    }

    private HttpRequest request(AiProvider provider, ProviderKey key) {
        HttpRequest.Builder request = HttpRequest.newBuilder(
                URI.create(addresses.apply(provider) + provider.checkPath())).GET();
        return (provider == AiProvider.ANTHROPIC
                ? request.header("x-api-key", key.getValue()).header("anthropic-version", "2023-06-01")
                : request.header("Authorization", "Bearer " + key.getValue())).build();
    }

    private static Result result(int status) {
        return switch (status) {
            case 200 -> Result.ACCEPTED;
            // Google calls a wrong key a bad request. The request is the same each time, so nothing else is bad in it.
            case 400, 401, 402, 403 -> Result.REFUSED;
            default -> Result.UNKNOWN;
        };
    }
}
