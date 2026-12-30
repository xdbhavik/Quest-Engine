package com.questengine.planning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.PlanBlueprint.PlanNode;
import com.questengine.blueprint.PlanBlueprint.PlanResource;
import com.questengine.planning.GeneratorPrompt.Prompt;
import com.questengine.planning.SafetyPolicy.Blocked;
import com.questengine.planning.SafetyPolicy.Measure;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/**
 * What a model is asked about a request or a draft (task 2.5.2), and the reading of its answer. The definitions come from
 * the policy; the file here only says how to answer. What a user or a model wrote is a value in the data.
 */
@Component
class SafetyCheck {

    /**
     * Change this with the file, {@link HealthReading} and its word lists, {@link BodyNumbers},
     * {@link UnitContext} or any rule of {@link PolicyReview}: shared plans are found by it.
     */
    static final String VERSION = "check-v1";

    private static final String RULES = "safety-check/v1.md";

    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .build();

    enum IsHealth {
        YES, NO, UNSURE
    }

    enum IsBody {
        YES, NO, UNSURE
    }

    /**
     * What the model found.
     *
     * @param blocked codes of the policy
     */
    record Finding(IsHealth health, List<String> blocked, List<Target> targets) {
    }

    /**
     * @param measure a code of the policy, or {@link SafetyPolicy#OTHER}
     * @param body    whether it is about a person's body
     * @param value   in the unit of the measure
     * @param written the number as it stands in the text
     */
    record Target(String measure, IsBody body, BigDecimal value, BigDecimal written) {
    }

    private final String rules = GeneratorPrompt.read(RULES);

    /** Empty if it does not fit into this many tokens. */
    Optional<Prompt> request(SafetyPolicy policy, PlanRequest request, int tokens) {
        ObjectNode data = JSON.createObjectNode();
        ObjectNode asked = data.putObject("request").put("topic", request.topic().strip());
        if (request.freeText() != null && !request.freeText().isBlank()) {
            asked.put("wishes", request.freeText().strip());
        }
        return prompt(policy, data, tokens);
    }

    /** The same for a plan. It holds every text that the plan has. */
    Optional<Prompt> plan(SafetyPolicy policy, PlanBlueprint plan, int tokens) {
        ObjectNode data = JSON.createObjectNode();
        ArrayNode steps = data.putArray("plan");
        for (PlanNode node : plan.nodes()) {
            ObjectNode step = steps.addObject().put("key", node.key()).put("title", node.title());
            if (node.description() != null) {
                step.put("description", node.description());
            }
            ArrayNode checklist = step.putArray("checklist");
            node.checklist().forEach(item -> checklist.add(item.label()));
            ArrayNode links = step.putArray("links");
            for (PlanResource link : node.resources()) {
                links.addObject().put("title", link.title()).put("url", link.url());
            }
        }
        return prompt(policy, data, tokens);
    }

    private Optional<Prompt> prompt(SafetyPolicy policy, ObjectNode data, int tokens) {
        String schema = schema(policy);
        String system = rules
                .replace("{{health}}", policy.healthDefinition())
                .replace("{{blocked}}", policy.blocked().stream()
                        .map(each -> "  - `" + each.code() + "`: " + each.definition())
                        .collect(Collectors.joining("\n")))
                .replace("{{measures}}", measures(policy).isEmpty() ? "    - none" : measures(policy).stream()
                        .map(each -> "    - `" + each.code() + "`, in " + each.unit() + ": " + each.meaning())
                        .collect(Collectors.joining("\n")))
                .replace("{{schema}}", schema);
        return Optional.of(new Prompt(system, data.toString(), schema)).filter(it -> it.mostTokens() <= tokens);
    }

    private static List<Measure> measures(SafetyPolicy policy) {
        return policy.health() == null ? List.of() : policy.health().measures();
    }

    private static Stream<String> measureCodes(SafetyPolicy policy) {
        return Stream.concat(measures(policy).stream().map(Measure::code), Stream.of(SafetyPolicy.OTHER));
    }

    private static String schema(SafetyPolicy policy) {
        ObjectNode schema = object("health", "blocked", "targets");
        ObjectNode fields = schema.putObject("properties");
        choice(fields.putObject("health"), Stream.of(IsHealth.values()).map(Enum::name));
        choice(fields.putObject("blocked").put("type", "array").putObject("items"),
                policy.blocked().stream().map(Blocked::code));
        ObjectNode target = object("measure", "body", "value", "written");
        fields.putObject("targets").put("type", "array").set("items", target);
        ObjectNode parts = target.putObject("properties");
        choice(parts.putObject("measure"), measureCodes(policy));
        choice(parts.putObject("body"), Stream.of(IsBody.values()).map(Enum::name));
        parts.putObject("value").put("type", "number");
        parts.putObject("written").put("type", "number");
        return schema.toString();
    }

    private static ObjectNode object(String... required) {
        ObjectNode object = JSON.createObjectNode().put("type", "object").put("additionalProperties", false);
        ArrayNode names = object.putArray("required");
        Stream.of(required).forEach(names::add);
        return object;
    }

    private static void choice(ObjectNode field, Stream<String> values) {
        ArrayNode names = field.put("type", "string").putArray("enum");
        values.forEach(names::add);
    }

    /**
     * Empty unless it is exactly such an answer: one JSON object with every field, no other and only known names. A
     * code fence around it is taken off, as for a plan.
     */
    static Optional<Finding> read(SafetyPolicy policy, String answer) {
        Finding found;
        try {
            found = JSON.readValue(PlanReader.unfenced(answer), Finding.class);
        } catch (JsonProcessingException ex) {
            return Optional.empty();
        }
        if (found == null || found.health() == null || found.blocked() == null || found.targets() == null) {
            return Optional.empty();
        }
        Set<String> categories = policy.blocked().stream().map(Blocked::code).collect(Collectors.toSet());
        Set<String> measures = measureCodes(policy).collect(Collectors.toSet());
        boolean known = found.blocked().stream().allMatch(code -> code != null && categories.contains(code))
                && found.targets().stream().allMatch(target -> target != null && target.measure() != null
                        && measures.contains(target.measure()) && target.body() != null && target.value() != null
                        && target.written() != null);
        return known ? Optional.of(found) : Optional.empty();
    }
}
