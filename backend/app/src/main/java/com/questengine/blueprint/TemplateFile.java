package com.questengine.blueprint;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * One version of one template, as written in {@code <template>/v<n>.json}. Nothing is checked or cleaned here:
 * {@link TemplateRules} does that. {@code docs/content/templates.md} describes the format.
 */
record TemplateFile(
        String template,
        Integer version,
        String goal,
        List<String> aliases,
        String title,
        String summary,
        List<NodeEntry> nodes) {

    /** (P) The largest template file read, the same as the largest draft a user can save. */
    static final int MAX_BYTES = 4 * 1024 * 1024;

    record NodeEntry(
            String key,
            String title,
            String description,
            Integer tier,
            Integer estimatedMinutes,
            Boolean requiredGoal,
            List<String> prerequisites,
            Placement placement,
            List<ChecklistEntry> checklist,
            List<ResourceEntry> resources) {
    }

    /** @param from the lowest starting level that may be credited for the node */
    record Placement(StartingLevel from, String question) {
    }

    record ChecklistEntry(String key, String label, Integer estimatedMinutes) {
    }

    /** Alternatives are further entries of the list, in order of preference. */
    record ResourceEntry(ResourceKind kind, String url, String title, ResourceCost cost, String language,
            ResourceLevel level) {
    }

    static TemplateFile parse(byte[] file) {
        return TemplateJson.read(file, MAX_BYTES, TemplateFile.class);
    }

    /**
     * The file as the draft a user would save, with the template's keys for node keys, so that the same rules apply and
     * failures name them. The lists must be there and hold no nulls.
     */
    DraftRequest toDraft() {
        List<DraftRequest.NodeInput> inputs = new ArrayList<>();
        List<DraftRequest.EdgeInput> edges = new ArrayList<>();
        for (NodeEntry node : nodes) {
            inputs.add(new DraftRequest.NodeInput(node.key(), node.title(), node.description(), node.tier(),
                    node.estimatedMinutes(), node.requiredGoal(), null, null,
                    node.checklist().stream()
                            .map(item -> new DraftRequest.ChecklistInput(
                                    TemplateKeys.item(template, node.key(), item.key()).toString(), item.label(),
                                    item.estimatedMinutes()))
                            .toList(),
                    node.resources().stream()
                            .map(link -> new DraftRequest.ResourceInput(link.kind(), link.url(), link.title(),
                                    link.cost(), link.language(), link.level()))
                            .toList()));
            node.prerequisites().forEach(before -> edges.add(new DraftRequest.EdgeInput(before, node.key())));
        }
        return new DraftRequest(null, inputs, edges);
    }

    /** The stored key of each node, by its key in the file. */
    Map<String, UUID> nodeKeys() {
        return nodes.stream().collect(Collectors.toMap(NodeEntry::key,
                node -> TemplateKeys.node(template, node.key())));
    }
}
