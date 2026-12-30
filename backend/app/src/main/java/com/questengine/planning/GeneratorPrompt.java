package com.questengine.planning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.shared.config.QuestEngineProperties;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * What the model is told (task 2.4.2). Our rules are the system message. Everything a user wrote is a value in one JSON
 * object, the user message, which the rules call data. The rules are a file with a version: a change to them is a new
 * file and a new {@link #VERSION}, since plans in the shared cache are found by it.
 */
@Component
class GeneratorPrompt {

    static final String VERSION = "generator-v2";

    private static final String RULES = "generator/v2.md";
    private static final String SCHEMA = "generator/plan-schema.json";

    /** For what the providers add around the messages. */
    private static final int MARGIN = 500;

    private static final ObjectMapper JSON = new ObjectMapper();

    /** @param schema that the rules hold too, for providers that take it on its own */
    record Prompt(String system, String user, String schema) {

        /** A token is at least one byte, so this many tokens are never exceeded. It counts the schema twice. */
        int mostTokens() {
            return bytes(system) + bytes(user) + bytes(schema) + MARGIN;
        }

        private static int bytes(String text) {
            return text.getBytes(StandardCharsets.UTF_8).length;
        }

        /** It holds a user's words. */
        @Override
        public String toString() {
            return "Prompt[***]";
        }
    }

    private final String rules;
    private final String schema;

    GeneratorPrompt(QuestEngineProperties properties) {
        QuestEngineProperties.Generation limits = properties.generation();
        this.schema = compact(read(SCHEMA));
        this.rules = read(RULES)
                .replace("{{minNodes}}", String.valueOf(limits.minNodes()))
                .replace("{{maxNodes}}", String.valueOf(limits.maxNodes()))
                .replace("{{minMinutes}}", String.valueOf(limits.minNodeMinutes()))
                .replace("{{maxMinutes}}", String.valueOf(limits.maxNodeMinutes()))
                .replace("{{hosts}}", String.join(", ", limits.resourceHosts()))
                .replace("{{schema}}", schema);
    }

    /**
     * A request that may be shared is asked for with exactly what others would share it by, so that its plan holds
     * nothing else.
     *
     * @param health   what applies to a plan about health, or null for any other. Only its limits are told
     * @param problems what was wrong with the last draft, or null. Left out if there is no room for it
     * @return empty if the request does not fit into this many tokens
     */
    Optional<Prompt> of(PlanRequest request, SafetyPolicy.Health health, JsonNode problems, int tokens) {
        ObjectNode data = JSON.createObjectNode();
        data.set("request", ShareableRequest.screen(request).shareable()
                .map(GeneratorPrompt::shared)
                .orElseGet(() -> own(request)));
        if (health != null) {
            data.set("healthLimits", PlanChecks.limits(health.measures()));
        }
        Optional<Prompt> plain = prompt(data, tokens);
        if (problems == null || plain.isEmpty()) {
            return plain;
        }
        data.set("previousProblems", problems);
        return prompt(data, tokens).or(() -> plain);
    }

    private Optional<Prompt> prompt(ObjectNode data, int tokens) {
        return Optional.of(new Prompt(rules, data.toString(), schema)).filter(prompt -> prompt.mostTokens() <= tokens);
    }

    private static ObjectNode shared(ShareableRequest request) {
        return JSON.createObjectNode()
                .put("topic", request.topic())
                .put("startingLevel", request.level().name())
                .put("resourceLanguage", request.language())
                .put("resourceCost", request.cost().name());
    }

    private static ObjectNode own(PlanRequest request) {
        ObjectNode data = JSON.createObjectNode()
                .put("topic", request.topic().strip())
                .put("startingLevel", request.level().name())
                .put("resourceLanguage",
                        request.language() == null ? ShareableRequest.ANY_LANGUAGE : request.language())
                .put("resourceCost", request.cost().name());
        if (request.freeText() != null && !request.freeText().isBlank()) {
            data.put("wishes", request.freeText().strip());
        }
        return data;
    }

    /** With the same line endings wherever it was checked out. */
    static String read(String file) {
        try {
            return new ClassPathResource(file).getContentAsString(StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static String compact(String json) {
        try {
            return JSON.readTree(json).toString();
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("The plan schema is not JSON");
        }
    }
}
