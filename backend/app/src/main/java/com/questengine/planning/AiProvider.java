package com.questengine.planning;

import java.util.Arrays;
import java.util.Locale;

/**
 * The companies whose models can be called. The address of each is fixed here, so that no setting can send a key or a
 * user's words anywhere else.
 */
enum AiProvider {
    ANTHROPIC("https://api.anthropic.com");

    private final String address;

    AiProvider(String address) {
        this.address = address;
    }

    /** Without a slash at the end. */
    String address() {
        return address;
    }

    /** The environment variable that holds our key for it. */
    String keyName() {
        return name() + "_API_KEY";
    }

    /** @param name as it begins a model's name in the settings, in lowercase */
    static AiProvider of(String name) {
        return Arrays.stream(values())
                .filter(provider -> provider.name().toLowerCase(Locale.ROOT).equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("There is no model provider called " + name));
    }
}
