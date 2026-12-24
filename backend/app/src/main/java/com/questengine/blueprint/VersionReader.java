package com.questengine.blueprint;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Reads a stored version. It does no permission check: callers check who may see the roadmap first. */
@Component
class VersionReader {

    private final RoadmapVersionRepository versions;
    private final NodeRepository nodes;
    private final EdgeRepository edges;
    private final ChecklistItemRepository checklistItems;
    private final ResourceRepository resources;

    VersionReader(RoadmapVersionRepository versions, NodeRepository nodes, EdgeRepository edges,
            ChecklistItemRepository checklistItems, ResourceRepository resources) {
        this.versions = versions;
        this.nodes = nodes;
        this.edges = edges;
        this.checklistItems = checklistItems;
        this.resources = resources;
    }

    VersionView read(UUID versionId) {
        RoadmapVersion version = versions.findById(versionId).orElseThrow();
        Map<UUID, List<ChecklistItem>> checklists = checklistItems.ofVersion(versionId).stream()
                .collect(Collectors.groupingBy(ChecklistItem::nodeId));
        Map<UUID, List<Resource>> links = resources.ofVersion(versionId).stream()
                .collect(Collectors.groupingBy(Resource::nodeId));
        return new VersionView(version.id(), version.versionNo(), version.parentVersionId(), version.createdBy(),
                version.createdAt(),
                nodes.ofVersion(versionId).stream()
                        .map(node -> view(node, checklists.getOrDefault(node.id(), List.of()),
                                links.getOrDefault(node.id(), List.of())))
                        .toList(),
                edges.ofVersion(versionId).stream()
                        .map(edge -> new VersionView.EdgeView(edge.fromNodeKey(), edge.toNodeKey()))
                        .toList());
    }

    private static VersionView.NodeView view(Node node, List<ChecklistItem> checklist, List<Resource> links) {
        return new VersionView.NodeView(node.nodeKey(), node.title(), node.description(), node.tier(),
                node.estimatedMinutes(), node.requiredGoal(), node.positionHint(), node.xpValue(),
                checklist.stream()
                        .map(item -> new VersionView.ChecklistView(item.checklistKey(), item.label(),
                                item.estimatedMinutes()))
                        .toList(),
                links.stream()
                        .map(link -> new VersionView.ResourceView(link.kind(), link.url(), link.title(), link.cost(),
                                link.language(), link.level()))
                        .toList());
    }
}
