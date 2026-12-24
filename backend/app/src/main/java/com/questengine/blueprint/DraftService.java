package com.questengine.blueprint;

import com.questengine.graph.GraphEdge;
import com.questengine.graph.GraphFailure;
import com.questengine.graph.GraphFailureCode;
import com.questengine.graph.GraphLimits;
import com.questengine.graph.GraphNode;
import com.questengine.graph.GraphValidator;
import com.questengine.graph.SkillGraph;
import com.questengine.graph.ValidationResult;
import com.questengine.identity.OwnerCheck;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.error.ApiException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saves a draft as the next version of a roadmap, in one transaction. The roadmap row is locked first, so two saves
 * from the same base take turns and the second one is refused. Code that also locks a user or an enrollment locks in
 * the order user, roadmap, enrollment.
 */
@Service
class DraftService {

    private static final Set<GraphFailureCode> LIMITS =
            Set.of(GraphFailureCode.TOO_MANY_NODES, GraphFailureCode.TOO_MANY_EDGES);

    private final RoadmapRepository roadmaps;
    private final RoadmapVersionRepository versions;
    private final NodeRepository nodes;
    private final ChecklistItemRepository checklistItems;
    private final VersionWriter writer;
    private final VersionReader reader;
    private final OwnerCheck owners;
    private final GraphLimits limits;

    DraftService(RoadmapRepository roadmaps, RoadmapVersionRepository versions, NodeRepository nodes,
            ChecklistItemRepository checklistItems, VersionWriter writer, VersionReader reader, OwnerCheck owners,
            QuestEngineProperties properties) {
        this.roadmaps = roadmaps;
        this.versions = versions;
        this.nodes = nodes;
        this.checklistItems = checklistItems;
        this.writer = writer;
        this.reader = reader;
        this.owners = owners;
        this.limits = new GraphLimits(properties.graph().maxNodes(), properties.graph().maxEdges());
    }

    /** Every valid save becomes the latest version (decision C10). Nothing is written unless all of it is. */
    @Transactional
    DraftResponse save(UUID roadmapId, DraftRequest draft) {
        Roadmap roadmap = owners.require(roadmaps.lockLive(roadmapId), Roadmap::ownerId);
        UUID latest = roadmap.latestVersionId();
        if (!Objects.equals(draft.baseVersionId(), latest)) {
            throw outdated(latest);
        }
        check(draft, latest);

        Map<String, UUID> keys = DraftKeys.assign(draft.nodes());
        UUID versionId = writer.insert(roadmapId, latest, draft, keys);
        roadmap.advanceTo(versionId);
        // Written now, so that a failure here rolls back before anything is answered.
        roadmaps.flush();

        Map<String, UUID> assigned = keys.entrySet().stream()
                .filter(key -> DraftKeys.isNew(key.getKey()))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return new DraftResponse(reader.read(versionId), assigned);
    }

    /**
     * Over a size limit, only the limit failures are reported, so the answer cannot outgrow the request. Then the keys
     * are checked, then every graph gate. Failures name nodes by the keys the client sent.
     */
    private void check(DraftRequest draft, UUID base) {
        ValidationResult result = GraphValidator.validate(graphOf(draft), limits);
        if (result instanceof ValidationResult.Invalid invalid) {
            List<GraphFailure> overLimit = invalid.failures().stream()
                    .filter(failure -> LIMITS.contains(failure.code()))
                    .toList();
            if (!overLimit.isEmpty()) {
                throw refused(overLimit);
            }
        }
        new DraftKeys(keysOf(base)).check(draft.nodes());
        if (result instanceof ValidationResult.Invalid invalid) {
            throw refused(invalid.failures());
        }
    }

    private static SkillGraph graphOf(DraftRequest draft) {
        return new SkillGraph(
                draft.nodes().stream()
                        .map(node -> new GraphNode(node.key(), node.estimatedMinutes(), node.requiredGoal(),
                                node.prerequisiteMode()))
                        .toList(),
                draft.edges().stream().map(edge -> new GraphEdge(edge.from(), edge.to())).toList());
    }

    private Map<UUID, Set<UUID>> keysOf(UUID versionId) {
        if (versionId == null) {
            return Map.of();
        }
        Map<UUID, Set<UUID>> checklists = checklistItems.ofVersion(versionId).stream()
                .collect(Collectors.groupingBy(ChecklistItem::nodeId,
                        Collectors.mapping(ChecklistItem::checklistKey, Collectors.toSet())));
        return nodes.ofVersion(versionId).stream()
                .collect(Collectors.toMap(Node::nodeKey, node -> checklists.getOrDefault(node.id(), Set.of())));
    }

    private ApiException outdated(UUID latest) {
        Map<String, Object> details = latest == null ? Map.of() : Map.of(
                "latestVersionId", latest,
                "latestVersionNo", versions.findById(latest).orElseThrow().versionNo());
        return ApiException.conflict("The roadmap has changed since this draft was started.", details);
    }

    private static ApiException refused(List<GraphFailure> failures) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_GRAPH", "The roadmap is not valid.",
                Map.of("failures", failures));
    }
}
