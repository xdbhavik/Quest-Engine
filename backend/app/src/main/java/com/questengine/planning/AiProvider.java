package com.questengine.planning;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/**
 * The companies whose models can be called. The address of each is fixed here, so that no setting can send a key or a
 * user's words anywhere else.
 */
enum AiProvider {
    ANTHROPIC("https://api.anthropic.com", "/v1/models"),
    OPENAI("https://api.openai.com/v1", "/models"),
    /** Google's address for clients of the OpenAI kind. */
    GEMINI("https://generativelanguage.googleapis.com/v1beta/openai", "/models"),
    /** Its list of models is public, so a key is checked by asking about the key itself. */
    OPENROUTER("https://openrouter.ai/api/v1", "/key"),
    GROQ("https://api.groq.com/openai/v1", "/models");

    private final String address;
    private final String checkPath;

    AiProvider(String address, String checkPath) {
        this.address = address;
        this.checkPath = checkPath;
    }

    /** Without a slash at the end. */
    String address() {
        return address;
    }

    /** Where a request that uses no tokens tells whether a key is accepted. */
    String checkPath() {
        return checkPath;
    }

    /** Its name in the settings and for clients. */
    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The environment variable that holds our key for it. */
    String keyName() {
        return name() + "_API_KEY";
    }

    /** @param name as it begins a model's name in the settings, in lowercase */
    static AiProvider of(String name) {
        return find(name)
                .orElseThrow(() -> new IllegalStateException("There is no model provider called " + name));
    }

    /** The same, or empty if there is none of that name. */
    static Optional<AiProvider> find(String name) {
        return Arrays.stream(values()).filter(provider -> provider.id().equals(name)).findFirst();
    }
}
