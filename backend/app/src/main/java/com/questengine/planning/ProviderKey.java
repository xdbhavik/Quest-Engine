package com.questengine.planning;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.regex.Pattern;
import org.springframework.ai.model.ApiKey;

/**
 * A secret that pays for model calls. It is handed from method to method and kept nowhere else: not in a field of
 * anything that outlives a call, a thread-local, the logging context, a job or an error.
 */
final class ProviderKey implements ApiKey {

    /** What may stand in a header. Anything else would be refused later, with a message that repeats the key. */
    private static final Pattern SENDABLE = Pattern.compile("[\\x21-\\x7E]{1,500}");

    private final String value;

    private ProviderKey(String value) {
        this.value = value;
    }

    /** @throws IllegalArgumentException if it cannot be a key. The message does not hold it */
    static ProviderKey of(String value) {
        if (!SENDABLE.matcher(value).matches()) {
            throw new IllegalArgumentException("A provider key is 1 to 500 letters, digits and signs without spaces");
        }
        return new ProviderKey(value);
    }

    @Override
    public String getValue() {
        return value;
    }

    /** Also what JSON would show. */
    @JsonValue
    @Override
    public String toString() {
        return "ProviderKey[***]";
    }
}
