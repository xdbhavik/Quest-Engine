package com.questengine.planning;

import com.questengine.shared.config.QuestEngineProperties;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * How each model in the settings is called. A model's name is its provider and the provider's own name for it, such as
 * {@code anthropic/some-model}, so usage, allowance and shared plans are kept apart by provider. A name or setting that
 * could not work stops startup.
 */
@Component
class SupportedModels {

    /** @param id the provider's own name for the model, which may hold a slash itself */
    record SupportedModel(AiProvider provider, String id, QuestEngineProperties.Model settings) {

        boolean isPlaceholder() {
            return id.equals(PLACEHOLDER);
        }
    }

    /** The model in the settings until someone chooses a real one. */
    private static final String PLACEHOLDER = "placeholder-model";

    private final Map<String, SupportedModel> models = new HashMap<>();

    SupportedModels(QuestEngineProperties properties) {
        properties.ai().models().forEach((name, settings) -> models.put(name, supported(name, settings)));
    }

    /** @throws IllegalStateException if the model is not in the settings */
    AiProvider providerOf(String name) {
        return find(name).orElseThrow(() -> new IllegalStateException("Model " + name + " is not in the settings"))
                .provider();
    }

    Set<String> names() {
        return Set.copyOf(models.keySet());
    }

    /** Empty if the model is no longer in the settings. */
    Optional<SupportedModel> find(String name) {
        return Optional.ofNullable(models.get(name));
    }

    private static SupportedModel supported(String name, QuestEngineProperties.Model settings) {
        int slash = name.indexOf('/');
        if (slash < 1 || slash == name.length() - 1) {
            throw new IllegalStateException("Model " + name + " must be named as provider/model");
        }
        AiProvider provider = AiProvider.of(name.substring(0, slash));
        if (provider == AiProvider.ANTHROPIC && settings.reasoningEffort() != null) {
            // Ignoring it would leave someone thinking that it limits the cost.
            throw new IllegalStateException("Model " + name + " cannot have a reasoning effort: the library in use "
                    + "cannot send one to this provider");
        }
        if ((provider == AiProvider.OPENROUTER) != (settings.upstream() != null)) {
            throw new IllegalStateException("Model " + name + (settings.upstream() == null
                    ? " needs an upstream, the one company that OpenRouter may pass requests on to"
                    : " cannot have an upstream, which only OpenRouter has"));
        }
        return new SupportedModel(provider, name.substring(slash + 1), settings);
    }
}
