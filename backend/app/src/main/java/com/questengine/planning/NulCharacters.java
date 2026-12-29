package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;

/** PostgreSQL stores the NUL character neither in text nor in jsonb. */
final class NulCharacters {

    private NulCharacters() {
    }

    /** True if any text or field name in the value holds one. */
    static boolean in(JsonNode node) {
        if (node.isTextual()) {
            return node.textValue().indexOf('\0') >= 0;
        }
        if (node.isObject() && node.properties().stream().anyMatch(field -> field.getKey().indexOf('\0') >= 0)) {
            return true;
        }
        for (JsonNode child : node) {
            if (in(child)) {
                return true;
            }
        }
        return false;
    }
}
