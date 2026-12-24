package com.questengine.blueprint;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Draft request bodies, as maps that a test can change before sending them. */
final class Drafts {

    private Drafts() {
    }

    static Map<String, Object> node(String key, boolean goal) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("key", key);
        node.put("title", "Node " + key);
        node.put("tier", 1);
        node.put("estimatedMinutes", 30);
        node.put("requiredGoal", goal);
        node.put("checklist", new ArrayList<>());
        node.put("resources", new ArrayList<>());
        return node;
    }

    static Map<String, Object> item(String key, String label) {
        Map<String, Object> item = new HashMap<>();
        item.put("key", key);
        item.put("label", label);
        item.put("estimatedMinutes", 10);
        return item;
    }

    static Map<String, Object> resource(String url) {
        return new HashMap<>(Map.of("kind", "DOC", "url", url, "title", "Guide", "cost", "FREE", "language", "en"));
    }

    static Map<String, Object> edge(String from, String to) {
        return Map.of("from", from, "to", to);
    }

    static Map<String, Object> draft(String base, List<Map<String, Object>> nodes, List<Map<String, Object>> edges) {
        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("baseVersionId", base);
        draft.put("nodes", nodes);
        draft.put("edges", edges);
        return draft;
    }

    /** Two nodes, the second a required goal that needs the first. */
    static Map<String, Object> simple(String base) {
        return draft(base, List.of(node("new:a", false), node("new:b", true)), List.of(edge("new:a", "new:b")));
    }
}
