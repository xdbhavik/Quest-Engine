package com.questengine.blueprint;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * The stored keys of a template's nodes and checklist items, derived from their names in the file. They are the same in
 * every version and every environment, so progress can follow them (project plan, section 2). The names never hold a
 * slash, so no two paths spell the same text.
 */
final class TemplateKeys {

    private TemplateKeys() {
    }

    static UUID node(String template, String node) {
        return of(template + "/" + node);
    }

    static UUID item(String template, String node, String item) {
        return of(template + "/" + node + "/" + item);
    }

    private static UUID of(String path) {
        return UUID.nameUUIDFromBytes(path.getBytes(StandardCharsets.UTF_8));
    }
}
