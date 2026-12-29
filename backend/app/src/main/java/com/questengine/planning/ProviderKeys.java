package com.questengine.planning;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Our keys. They come from the environment, one for each provider in use, and none is needed to start. They are not
 * settings of the application, whose values can appear in the message when one is not valid.
 */
@Component
class ProviderKeys {

    private final Map<AiProvider, ProviderKey> ours = new EnumMap<>(AiProvider.class);

    ProviderKeys(Environment environment) {
        for (AiProvider provider : AiProvider.values()) {
            String value = environment.getProperty(provider.keyName(), "").strip();
            if (value.isEmpty()) {
                continue;
            }
            try {
                ours.put(provider, ProviderKey.of(value));
            } catch (IllegalArgumentException ex) {
                throw new IllegalStateException(provider.keyName() + " does not hold a provider key");
            }
        }
    }

    /** Ours for this provider, if we have one. It must never pay for a job that is its user's own to pay for. */
    Optional<ProviderKey> ours(AiProvider provider) {
        return Optional.ofNullable(ours.get(provider));
    }
}
