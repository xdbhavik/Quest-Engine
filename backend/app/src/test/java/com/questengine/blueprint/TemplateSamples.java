package com.questengine.blueprint;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.shared.config.QuestEngineProperties;
import jakarta.validation.Validation;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Made-up templates, as maps that a test can change before writing them. */
final class TemplateSamples {

    private static final ObjectMapper JSON = new ObjectMapper();

    private TemplateSamples() {
    }

    static TemplateRules rules() {
        return new TemplateRules(Validation.buildDefaultValidatorFactory().getValidator(),
                new DraftGraph(new QuestEngineProperties(new QuestEngineProperties.Graph(200, 1000), null, null,
                        null, null, null, null, null, null, null, null, null, null)));
    }

    /** Two nodes: a creditable basic step, then the required goal that needs it. */
    static Map<String, Object> template(String name, int version) {
        Map<String, Object> first = node("first", false);
        first.put("placement", map("from", "INTERMEDIATE", "question", "Have you done the first step?"));
        Map<String, Object> last = node("last", true);
        last.put("prerequisites", list("first"));
        return map("template", name, "version", version, "goal", "Learn " + name, "aliases", list(name + " basics"),
                "title", "The " + name + " path", "summary", "A made-up roadmap for " + name + ".",
                "nodes", list(first, last));
    }

    static Map<String, Object> node(String key, boolean goal) {
        return map("key", key, "title", "Step " + key, "description", "What " + key + " is about.", "tier", 1,
                "estimatedMinutes", 30, "requiredGoal", goal, "prerequisites", list(),
                "checklist", list(item("read", "Read about it")),
                "resources", list(resource("https://example.com/" + key)));
    }

    static Map<String, Object> item(String key, String label) {
        return map("key", key, "label", label, "estimatedMinutes", 10);
    }

    static Map<String, Object> resource(String url) {
        return map("kind", "DOC", "url", url, "title", "Guide", "cost", "FREE", "language", "en",
                "level", "BEGINNER");
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> nodeAt(Map<String, Object> template, int index) {
        return (Map<String, Object>) ((List<Object>) template.get("nodes")).get(index);
    }

    @SuppressWarnings("unchecked")
    static <T> List<T> listIn(Map<String, Object> map, String field) {
        return (List<T>) map.get(field);
    }

    static byte[] bytes(Object value) {
        try {
            return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(value).getBytes(StandardCharsets.UTF_8);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static byte[] approvalOf(byte[] template) {
        return bytes(map("sha256", TemplateApproval.hash(template), "approvedBy", "test-reviewer",
                "approvedOn", "2026-01-02", "linksCheckedOn", "2026-01-01"));
    }

    /** The one example in the format guide. */
    static byte[] guideExample() {
        try {
            String guide = Files.readString(Path.of("../../docs/content/templates.md"));
            Matcher example = Pattern.compile("(?s)```json\\R(.*?)```").matcher(guide);
            if (!example.find()) {
                throw new IllegalStateException("The format guide has no example");
            }
            byte[] file = example.group(1).getBytes(StandardCharsets.UTF_8);
            if (example.find()) {
                throw new IllegalStateException("A second example would go unchecked");
            }
            return file;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    static Map<String, Object> map(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }

    @SafeVarargs
    static <T> List<T> list(T... values) {
        return new ArrayList<>(Arrays.asList(values));
    }
}
