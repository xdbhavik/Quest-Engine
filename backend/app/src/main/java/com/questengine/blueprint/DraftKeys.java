package com.questengine.blueprint;

import com.questengine.shared.error.ApiException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;

/**
 * The stable keys of one draft (project plan, section 2). The server makes every key. A client names a new node
 * {@code new:<label>}, and may otherwise send only keys it was given for the base version.
 */
final class DraftKeys {

    private static final String NEW = "new:";
    private static final int MAX_ERRORS = 100;

    private final Map<String, Set<String>> base;

    /** @param base the node keys of the base version, each with the checklist keys of that node */
    DraftKeys(Map<UUID, Set<UUID>> base) {
        this.base = base.entrySet().stream().collect(Collectors.toMap(
                node -> node.getKey().toString(),
                node -> node.getValue().stream().map(UUID::toString).collect(Collectors.toSet())));
    }

    /**
     * Refuses a node or checklist key that the base version does not have. One that was made up, one from another
     * roadmap and one moved from another node all get the same answer. A label used for two new nodes passes here: the
     * graph core reports it as a duplicate node key.
     *
     * @throws ApiException a 400 naming the fields
     */
    void check(List<DraftRequest.NodeInput> nodes) {
        List<Map<String, String>> errors = new ArrayList<>();
        for (int i = 0; i < nodes.size(); i++) {
            DraftRequest.NodeInput node = nodes.get(i);
            if (!isNew(node.key()) && !base.containsKey(node.key())) {
                errors.add(error("nodes[" + i + "].key", "is not a key of the base version"));
            }
            Set<String> known = base.getOrDefault(node.key(), Set.of());
            Set<String> used = new HashSet<>();
            for (int j = 0; j < node.checklist().size(); j++) {
                String key = node.checklist().get(j).key();
                String field = "nodes[" + i + "].checklist[" + j + "].key";
                if (key != null && !known.contains(key)) {
                    errors.add(error(field, "is not a key of the base version"));
                } else if (key != null && !used.add(key)) {
                    errors.add(error(field, "is used twice in this node"));
                }
            }
        }
        if (!errors.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Some fields are not valid.",
                    Map.of("fields", errors.subList(0, Math.min(errors.size(), MAX_ERRORS))));
        }
    }

    /**
     * The stored key of each node, by the key the client used. Call it after {@link #check} and after the graph has
     * passed validation, so that no two nodes share a key.
     */
    static Map<String, UUID> assign(List<DraftRequest.NodeInput> nodes) {
        Map<String, UUID> keys = new LinkedHashMap<>();
        for (DraftRequest.NodeInput node : nodes) {
            keys.put(node.key(), isNew(node.key()) ? UUID.randomUUID() : UUID.fromString(node.key()));
        }
        return keys;
    }

    static boolean isNew(String key) {
        return key.startsWith(NEW) && key.length() > NEW.length();
    }

    private static Map<String, String> error(String field, String message) {
        return Map.of("field", field, "message", message);
    }
}
