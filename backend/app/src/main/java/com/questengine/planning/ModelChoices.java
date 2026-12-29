package com.questengine.planning;

import com.questengine.planning.SupportedModels.SupportedModel;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.error.ApiException;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Which models a user can choose, with our key and with their own. With ours it is the one in use. With their own it is
 * any in the settings, as others are not tested and would waste the user's money, whose provider's terms were checked.
 */
@Component
class ModelChoices {

    private static final Logger log = LoggerFactory.getLogger(ModelChoices.class);

    private final AiModels models;
    private final SupportedModels supported;
    private final ProviderKeys keys;
    private final Set<AiProvider> own = EnumSet.noneOf(AiProvider.class);

    ModelChoices(AiModels models, SupportedModels supported, ProviderKeys keys, KeyCipher cipher,
            QuestEngineProperties properties) {
        this.models = models;
        this.supported = supported;
        this.keys = keys;
        List<AiProvider> allowed = properties.ownKeys().providers().stream().map(AiProvider::of).toList();
        if (cipher.isReady()) {
            own.addAll(allowed);
        } else if (!allowed.isEmpty()) {
            log.warn("Users cannot use keys of their own: there is no secret to encrypt them with");
        }
    }

    /** The model that our key pays for, or empty if there is none that could be called. */
    Optional<String> ours() {
        return supported.find(models.current())
                .filter(model -> !model.isPlaceholder() && keys.ours(model.provider()).isPresent())
                .map(model -> models.current());
    }

    /** The models that a user's own key can pay for, in order of name. */
    List<String> own() {
        return supported.names().stream().filter(this::isOwn).sorted().toList();
    }

    boolean isOwn(String model) {
        return supported.find(model).filter(found -> !found.isPlaceholder() && allowsOwn(found.provider()))
                .isPresent();
    }

    /**
     * The model for a request.
     *
     * @param model the name the user chose. With our key it may be null, for the one in use
     * @throws ApiException a 400 {@code MODEL_NOT_SUPPORTED} if it cannot be chosen, or a 503
     *     {@code GENERATION_UNAVAILABLE} if we have no model
     */
    String require(KeySource source, String model) {
        return switch (source) {
            case OURS -> {
                String current = ours().orElseThrow(() -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                        "GENERATION_UNAVAILABLE", "New plans cannot be generated right now. Try again later.",
                        Map.of()));
                if (model != null && !model.equals(current)) {
                    throw notSupported();
                }
                yield current;
            }
            case OWN -> {
                if (model == null || !isOwn(model)) {
                    throw notSupported();
                }
                yield model;
            }
        };
    }

    private static ApiException notSupported() {
        return new ApiException(HttpStatus.BAD_REQUEST, "MODEL_NOT_SUPPORTED",
                "This model cannot be used with this kind of key.", Map.of());
    }

    /** Whether users may save and use keys of their own for this provider. */
    boolean allowsOwn(AiProvider provider) {
        return own.contains(provider);
    }
}
