package com.questengine.planning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.exc.StreamReadException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.PlanBlueprint.PlanNode;
import com.questengine.blueprint.PlanProblem;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads what a model wrote as a plan. A field that a plan does not have, such as a node's XP, is dropped here, whoever
 * put it there.
 */
final class PlanReader {

    /** Far more than any output limit lets a model write. */
    static final int MAX_TEXT = 500_000;

    /** Some models put one around the JSON however they are asked. */
    private static final Pattern FENCE = Pattern.compile("```(?:json)?\\s*\\n(.*)\\n\\s*```",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private static final ObjectMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            // Some providers do not hold a model to the case of these.
            .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
            .build();

    /** @param plan null if there are problems. Otherwise its lists are there and hold no nulls */
    record Read(PlanBlueprint plan, List<PlanProblem> problems) {
    }

    private PlanReader() {
    }

    static Read read(String text) {
        if (text.length() > MAX_TEXT) {
            return refused(new PlanProblem("TOO_LONG", List.of(), MAX_TEXT));
        }
        Matcher fence = FENCE.matcher(text.strip());
        try {
            PlanBlueprint plan = JSON.readValue(fence.matches() ? fence.group(1) : text, PlanBlueprint.class);
            List<PlanProblem> missing = plan == null ? List.of(new PlanProblem("NOT_A_PLAN", List.of(), null))
                    : missing(plan);
            return missing.isEmpty() ? new Read(plan, List.of()) : new Read(null, missing);
        } catch (JsonMappingException ex) {
            // The message repeats the text, so only the place is kept.
            // Broken JSON inside a list or an object arrives here too, wrapped with its place.
            return refused(new PlanProblem(ex.getCause() instanceof StreamReadException ? "NOT_JSON" : "WRONG_TYPE",
                    place(ex), null));
        } catch (JsonProcessingException ex) {
            return refused(new PlanProblem("NOT_JSON", List.of(), null));
        }
    }

    private static Read refused(PlanProblem problem) {
        return new Read(null, List.of(problem));
    }

    /** Only fields that a plan has are read, so no name here was made up by the model. */
    private static List<String> place(JsonMappingException ex) {
        StringBuilder place = new StringBuilder();
        for (JsonMappingException.Reference step : ex.getPath()) {
            if (step.getFieldName() == null) {
                place.append('[').append(step.getIndex()).append(']');
            } else {
                place.append(place.isEmpty() ? "" : ".").append(step.getFieldName());
            }
        }
        return place.isEmpty() ? List.of() : List.of(place.toString());
    }

    private static List<PlanProblem> missing(PlanBlueprint plan) {
        List<PlanProblem> problems = new ArrayList<>();
        list("nodes", plan.nodes(), problems);
        list("edges", plan.edges(), problems);
        if (!problems.isEmpty()) {
            return problems;
        }
        for (int i = 0; i < plan.nodes().size(); i++) {
            PlanNode node = plan.nodes().get(i);
            list("nodes[" + i + "].checklist", node.checklist(), problems);
            list("nodes[" + i + "].resources", node.resources(), problems);
            if (node.key() == null) {
                problems.add(new PlanProblem("MISSING", "nodes[" + i + "].key"));
            }
        }
        for (int i = 0; i < plan.edges().size(); i++) {
            if (plan.edges().get(i).from() == null || plan.edges().get(i).to() == null) {
                problems.add(new PlanProblem("MISSING", "edges[" + i + "]"));
            }
        }
        return problems;
    }

    private static void list(String at, List<?> list, List<PlanProblem> problems) {
        if (list == null) {
            problems.add(new PlanProblem("MISSING", at));
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) == null) {
                problems.add(new PlanProblem("MISSING", at + "[" + i + "]"));
            }
        }
    }
}
