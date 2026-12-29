package com.questengine.planning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Drafts as a model would write them. */
final class Drafts {

    private static final ObjectMapper JSON = new ObjectMapper();

    private Drafts() {
    }

    /** Ten steps one after another, the last of them the goal, each with one free English page. */
    static ObjectNode valid() {
        return valid(10);
    }

    static ObjectNode valid(int size) {
        ObjectNode draft = JSON.createObjectNode();
        draft.putArray("nodes");
        draft.putArray("edges");
        for (int i = 0; i < size; i++) {
            ObjectNode node = draft.withArray("nodes").addObject().put("key", "step-" + i).put("title", "Step " + i)
                    .put("description", "Do step " + i + ".")
                    .put("tier", Math.min(20, 1 + i / 2)).put("estimatedMinutes", 60)
                    .put("requiredGoal", i == size - 1);
            node.putArray("checklist").addObject().put("label", "Read page " + i).put("estimatedMinutes", 20);
            node.putArray("resources").addObject().put("kind", "DOC").put("url", "https://en.wikipedia.org/wiki/P" + i)
                    .put("title", "Page " + i).put("cost", "FREE").put("language", "en").put("level", "BEGINNER");
            if (i > 0) {
                draft.withArray("edges").addObject().put("from", "step-" + (i - 1)).put("to", "step-" + i);
            }
        }
        return draft;
    }

    static ObjectNode node(ObjectNode draft, int index) {
        return (ObjectNode) draft.get("nodes").get(index);
    }

    static ObjectNode resource(ObjectNode draft, int index) {
        return (ObjectNode) node(draft, index).get("resources").get(0);
    }

    static ObjectNode item(ObjectNode draft, int index) {
        return (ObjectNode) node(draft, index).get("checklist").get(0);
    }

    static ObjectNode edge(ObjectNode draft, String from, String to) {
        return draft.withArray("edges").addObject().put("from", from).put("to", to);
    }
}
