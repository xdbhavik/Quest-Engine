package com.questengine.blueprint;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.questengine.shared.config.QuestEngineProperties;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads a JSON array but keeps only one element more than its limit, and skips the rest without building them. Bean
 * Validation checks every element of a list, so a {@code @Size} rule alone would not stop a body of a million empty
 * objects from being turned into a million objects and their errors. The one extra element is what tells the size
 * rules, and the graph core, that the list was too long.
 *
 * <p>Spring creates the subclasses, so they can read the configured limits.
 */
abstract class BoundedListDeserializer<T> extends JsonDeserializer<List<T>> {

    private final Class<T> type;
    private final int limit;

    BoundedListDeserializer(Class<T> type, int limit) {
        this.type = type;
        this.limit = limit;
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<T> deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        if (!parser.isExpectedStartArrayToken()) {
            return (List<T>) context.handleUnexpectedToken(List.class, parser);
        }
        List<T> kept = new ArrayList<>();
        for (JsonToken token = parser.nextToken(); token != JsonToken.END_ARRAY; token = parser.nextToken()) {
            if (kept.size() > limit) {
                parser.skipChildren();
            } else {
                kept.add(token == JsonToken.VALUE_NULL ? null : context.readValue(parser, type));
            }
        }
        return kept;
    }

    static final class Nodes extends BoundedListDeserializer<DraftRequest.NodeInput> {

        Nodes(QuestEngineProperties properties) {
            super(DraftRequest.NodeInput.class, properties.graph().maxNodes());
        }
    }

    static final class Edges extends BoundedListDeserializer<DraftRequest.EdgeInput> {

        Edges(QuestEngineProperties properties) {
            super(DraftRequest.EdgeInput.class, properties.graph().maxEdges());
        }
    }

    static final class Checklist extends BoundedListDeserializer<DraftRequest.ChecklistInput> {

        Checklist() {
            super(DraftRequest.ChecklistInput.class, DraftRequest.MAX_ITEMS_PER_NODE);
        }
    }

    static final class Resources extends BoundedListDeserializer<DraftRequest.ResourceInput> {

        Resources() {
            super(DraftRequest.ResourceInput.class, DraftRequest.MAX_RESOURCES_PER_NODE);
        }
    }
}
