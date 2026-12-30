package com.questengine.planning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.blueprint.GeneratedPlans;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The request as a GENERATE job stores it. The plan is made from this and nothing else (decision 0046): a field that is
 * not part of {@link PlanRequest}, such as the goal as it was first typed, is never read, so it reaches no model.
 */
final class GenerationInput {

    /** Bounded, so that no input makes matching it deep. */
    static final String LANGUAGE_FORMAT = "[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8}){0,3}";

    private static final Pattern LANGUAGE = Pattern.compile(LANGUAGE_FORMAT);
    private static final ObjectMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .build();

    private GenerationInput() {
    }

    static ObjectNode write(PlanRequest request) {
        return JSON.valueToTree(request);
    }

    /** Empty if it is not a request that a plan can be made for and saved. */
    static Optional<PlanRequest> read(JsonNode input) {
        try {
            return Optional.ofNullable(JSON.treeToValue(input, PlanRequest.class)).filter(GenerationInput::isUsable);
        } catch (JsonProcessingException ex) {
            return Optional.empty();
        }
    }

    private static boolean isUsable(PlanRequest request) {
        return GeneratedPlans.isTitle(request.topic()) && request.level() != null && request.cost() != null
                && (request.language() == null || LANGUAGE.matcher(request.language()).matches());
    }
}
