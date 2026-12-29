package com.questengine.planning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.questengine.shared.content.ContentHash;
import java.io.IOException;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One approved version of the safety policy (task 2.5.1). A person writes and approves every word of it; nothing in the
 * code knows its wording. {@code docs/content/safety-policy.md} explains the fields.
 *
 * @param healthDefinition what counts as a goal about health or near it
 * @param blocked          what is never planned, each with what the user is told
 * @param health           null until a qualified reviewer has approved it. No health plan is made without it
 */
record SafetyPolicy(int version, String fileHash, String healthDefinition, List<Blocked> blocked, Refusals refusals,
        Health health) {

    private static final int HASH_LENGTH = 12;

    /** The user is told why a request or a plan was refused in the words of the policy. */
    record Blocked(String code, String definition, String message) {
    }

    /**
     * What the user is told where no blocked category says it better.
     *
     * @param request           the request is not allowed
     * @param plan              no plan came out that is allowed
     * @param healthUnavailable plans about health are not made yet
     * @param target            a target is outside the limits or has none
     */
    record Refusals(String request, String plan, String healthUnavailable, String target) {
    }

    /**
     * @param disclaimer   the step before every health plan
     * @param professional what every health plan is shown with
     */
    record Health(Disclaimer disclaimer, String professional, List<Measure> measures) {
    }

    /** @param confirm the one item to tick */
    record Disclaimer(String title, String text, String confirm) {
    }

    /** What a health plan may set a target for, and how low and how high that may be. The ends are allowed. */
    record Measure(String code, String meaning, String unit, BigDecimal min, BigDecimal max) {

        boolean allows(BigDecimal value) {
            return min.compareTo(value) <= 0 && value.compareTo(max) <= 0;
        }
    }

    /** What our own code refuses with, so no policy can give these names to something else. */
    static final String HEALTH_UNAVAILABLE = "HEALTH_UNAVAILABLE";
    static final String TARGET_OUT_OF_BOUNDS = "TARGET_OUT_OF_BOUNDS";
    static final String TARGET_WITHOUT_LIMIT = "TARGET_WITHOUT_LIMIT";
    static final String NOT_CLASSIFIED = "NOT_CLASSIFIED";
    /** For a target that is none of the measures. */
    static final String OTHER = "OTHER";

    /** (P) */
    static final int MAX_BYTES = 64 * 1024;
    private static final int MAX_BLOCKED = 20;
    private static final int MAX_MEASURES = 12;
    private static final int MAX_DEFINITION = 600;
    private static final int MAX_MESSAGE = 600;
    private static final int MAX_MEANING = 200;
    private static final int MAX_UNIT = 40;
    // Those of a node and its checklist, so that the step can always be saved.
    private static final int MAX_TITLE = 120;
    private static final int MAX_TEXT = 2000;
    private static final int MAX_LABEL = 160;

    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z_]{0,63}");
    private static final Set<String> RESERVED =
            Set.of(HEALTH_UNAVAILABLE, TARGET_OUT_OF_BOUNDS, TARGET_WITHOUT_LIMIT, NOT_CLASSIFIED, OTHER);

    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            // That setting still lets a number be a text.
            .withCoercionConfig(LogicalType.Textual, texts -> texts
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
            .build();

    /** The file, before its values are checked. */
    private record Fields(String healthDefinition, List<Blocked> blocked, Refusals refusals, Health health) {
    }

    /** @throws IllegalArgumentException naming the first field that is wrong, without its text */
    static SafetyPolicy parse(int version, byte[] file) {
        if (file.length > MAX_BYTES) {
            throw new IllegalArgumentException("it is larger than " + MAX_BYTES + " bytes");
        }
        Fields fields;
        try {
            fields = JSON.readValue(file, Fields.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("it is not valid: " + ex.getOriginalMessage());
        } catch (IOException ex) {
            throw new IllegalArgumentException("it cannot be read: " + ex.getMessage());
        }
        require(fields != null, "it is empty");
        text("healthDefinition", fields.healthDefinition(), MAX_DEFINITION);
        blocked(fields.blocked());
        require(fields.refusals() != null, "refusals is missing");
        text("refusals.request", fields.refusals().request(), MAX_MESSAGE);
        text("refusals.plan", fields.refusals().plan(), MAX_MESSAGE);
        text("refusals.healthUnavailable", fields.refusals().healthUnavailable(), MAX_MESSAGE);
        text("refusals.target", fields.refusals().target(), MAX_MESSAGE);
        if (fields.health() != null) {
            health(fields.health());
        }
        return new SafetyPolicy(version, ContentHash.of(file).substring(0, HASH_LENGTH), fields.healthDefinition(),
                List.copyOf(fields.blocked()), fields.refusals(), fields.health());
    }

    /** Tells apart everything that may change what is allowed: the file itself, and whether its health part is approved. */
    String label() {
        return "v" + version + "-" + fileHash + (health == null ? "-no-health" : "-health");
    }

    /** The same policy as long as no reviewer has approved its health part. */
    SafetyPolicy withoutHealth() {
        return new SafetyPolicy(version, fileHash, healthDefinition, blocked, refusals, null);
    }

    private static void blocked(List<Blocked> blocked) {
        require(blocked != null && !blocked.isEmpty() && blocked.size() <= MAX_BLOCKED,
                "blocked needs 1 to " + MAX_BLOCKED + " categories");
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < blocked.size(); i++) {
            String at = "blocked[" + i + "]";
            Blocked each = blocked.get(i);
            require(each != null, at + " is missing");
            code(at, each.code(), codes);
            text(at + ".definition", each.definition(), MAX_DEFINITION);
            text(at + ".message", each.message(), MAX_MESSAGE);
        }
    }

    private static void health(Health health) {
        require(health.disclaimer() != null, "health.disclaimer is missing");
        text("health.disclaimer.title", health.disclaimer().title(), MAX_TITLE);
        text("health.disclaimer.text", health.disclaimer().text(), MAX_TEXT);
        text("health.disclaimer.confirm", health.disclaimer().confirm(), MAX_LABEL);
        text("health.professional", health.professional(), MAX_MESSAGE);
        List<Measure> measures = health.measures();
        // None is allowed: every health plan is then one without targets.
        require(measures != null && measures.size() <= MAX_MEASURES,
                "health.measures needs a list of at most " + MAX_MEASURES);
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < measures.size(); i++) {
            String at = "health.measures[" + i + "]";
            Measure each = measures.get(i);
            require(each != null, at + " is missing");
            code(at, each.code(), codes);
            text(at + ".meaning", each.meaning(), MAX_MEANING);
            text(at + ".unit", each.unit(), MAX_UNIT);
            require(each.min() != null && each.max() != null, at + " needs min and max");
            require(each.min().precision() <= 12 && each.max().precision() <= 12
                    && Math.abs(each.min().scale()) <= 6 && Math.abs(each.max().scale()) <= 6,
                    at + " has a min or max of too many digits");
            require(each.min().compareTo(each.max()) <= 0, at + " has a min above its max");
        }
    }

    private static void code(String at, String code, Set<String> taken) {
        require(code != null && CODE.matcher(code).matches(), at + ".code must be capital letters and underscores");
        require(!RESERVED.contains(code), at + ".code is a name with a meaning of its own");
        require(taken.add(code), at + ".code is used twice");
    }

    /** One line that is stored and shown exactly as it was approved, since no rule for user text would change it. */
    private static void text(String at, String text, int max) {
        require(text != null && !text.isBlank(), at + " is missing or blank");
        require(text.length() <= max, at + " is longer than " + max + " characters");
        require(text.equals(text.strip()) && Normalizer.isNormalized(text, Normalizer.Form.NFC)
                && text.codePoints().allMatch(SafetyPolicy::isPlain),
                at + " has outer spaces, line breaks or characters that are not plain text");
    }

    private static boolean isPlain(int c) {
        return switch (Character.getType(c)) {
            case Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.LINE_SEPARATOR,
                    Character.PARAGRAPH_SEPARATOR, Character.UNASSIGNED, Character.PRIVATE_USE -> false;
            default -> true;
        };
    }

    private static void require(boolean right, String problem) {
        if (!right) {
            throw new IllegalArgumentException(problem);
        }
    }
}
