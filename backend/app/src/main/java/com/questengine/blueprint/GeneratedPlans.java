package com.questengine.blueprint;

import com.questengine.graph.ValidationResult;
import jakarta.validation.Validator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns a plan into a user's own private roadmap (task 2.2.5). It is a preview: until the user accepts it, no roadmap
 * endpoint shows it (task 2.6.2).
 */
@Component
public class GeneratedPlans {

    /** The new roadmap and its first version. */
    public record Saved(UUID roadmapId, UUID versionId) {
    }

    /** The longest title that a roadmap can have. */
    public static final int MAX_TITLE = CreateRoadmapRequest.MAX_TITLE;

    private final RoadmapRepository roadmaps;
    private final VersionWriter writer;
    private final Validator validator;
    private final DraftGraph graph;

    GeneratedPlans(RoadmapRepository roadmaps, VersionWriter writer, Validator validator, DraftGraph graph) {
        this.roadmaps = roadmaps;
        this.writer = writer;
        this.validator = validator;
        this.graph = graph;
    }

    /** Whether a roadmap can be called this. */
    public static boolean isTitle(String text) {
        String title = PlainText.line(text, CreateRoadmapRequest.MAX_TITLE);
        return title != null && !title.isBlank() && title.length() <= CreateRoadmapRequest.MAX_TITLE;
    }

    /** Whether the plan passes the field rules and graph gates of a user's own save. Its lists must hold no nulls. */
    public boolean isValid(PlanBlueprint plan) {
        return isValid(draft(plan));
    }

    private boolean isValid(DraftRequest draft) {
        return validator.validate(draft).isEmpty() && graph.validate(draft) instanceof ValidationResult.Valid;
    }

    /**
     * Copies a plan from the shared cache. The roadmap is private, and every key and ID in it is new, so that two copies
     * have none in common. The caller holds the owner's row, and checks nothing but who that is.
     *
     * @param title the owner's own words for the topic
     * @throws IllegalArgumentException if the plan is not valid
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Saved saveCached(UUID ownerId, String title, PlanBlueprint plan) {
        return save(ownerId, title, plan, VersionOrigin.CACHE);
    }

    /**
     * Saves a plan that a model has just written for this user, in the same way. Every key in it is ours, and so is the
     * XP, which is worked out from the minutes (task 2.4.5).
     *
     * @throws IllegalArgumentException if the plan is not valid
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Saved saveGenerated(UUID ownerId, String title, PlanBlueprint plan) {
        return save(ownerId, title, plan, null);
    }

    private Saved save(UUID ownerId, String title, PlanBlueprint plan, VersionOrigin origin) {
        DraftRequest draft = draft(plan);
        if (!isValid(draft)) {
            throw new IllegalArgumentException("The plan is not valid");
        }
        Map<String, UUID> keys = new HashMap<>();
        draft.nodes().forEach(node -> keys.put(node.key(), UUID.randomUUID()));

        Roadmap roadmap = roadmaps.saveAndFlush(
                Roadmap.hidden(ownerId, PlainText.line(title, CreateRoadmapRequest.MAX_TITLE)));
        UUID versionId = writer.insert(roadmap.id(), null, VersionAuthor.AI, origin, draft, keys);
        roadmap.advanceTo(versionId);
        roadmaps.flush();
        return new Saved(roadmap.id(), versionId);
    }

    /** Checklist items have no key here, so each gets a new one when it is written. */
    static DraftRequest draft(PlanBlueprint plan) {
        return new DraftRequest(null,
                plan.nodes().stream()
                        .map(node -> new DraftRequest.NodeInput(node.key(), node.title(), node.description(),
                                node.tier(), node.estimatedMinutes(), node.requiredGoal(), null, null,
                                node.checklist().stream()
                                        .map(item -> new DraftRequest.ChecklistInput(null, item.label(),
                                                item.estimatedMinutes()))
                                        .toList(),
                                node.resources().stream()
                                        .map(link -> new DraftRequest.ResourceInput(link.kind(), link.url(),
                                                link.title(), link.cost(), link.language(), link.level()))
                                        .toList()))
                        .toList(),
                plan.edges().stream().map(edge -> new DraftRequest.EdgeInput(edge.from(), edge.to())).toList());
    }
}
