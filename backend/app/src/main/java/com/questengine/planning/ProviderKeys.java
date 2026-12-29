package com.questengine.planning;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Finds the key that pays for a job. Ours come from the environment, one for each provider in use, and none is needed to
 * start. They are not settings of the application, whose values can appear in the message when one is not valid.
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

    /** Whether new jobs could be paid for by us. */
    boolean haveOurs(AiProvider provider) {
        return ours.containsKey(provider);
    }

    /**
     * The key for one call for this job. Ask again before each call. The job as it is stored decides whose key it is,
     * never the request: every job is paid for with ours until package 2.4b lets it be its owner's.
     */
    Optional<ProviderKey> forJob(Job job, AiProvider provider) {
        return Optional.ofNullable(ours.get(provider));
    }
}
