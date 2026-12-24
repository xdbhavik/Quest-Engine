package com.questengine.blueprint;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/**
 * A whole graph to save as the next version. Text is cleaned as it is read, so the rules apply to what will be stored.
 * The node and edge limits are not rules here: the graph core checks them. Every list is cut short while it is read,
 * by {@link BoundedListDeserializer}, so the rules run over a bounded number of elements.
 *
 * <p>The caps on checklist items and resources are PLACEHOLDERS: neither plan gives them.
 *
 * @param baseVersionId the latest version the editor started from, null before the first save
 */
record DraftRequest(
        UUID baseVersionId,
        @JsonDeserialize(using = BoundedListDeserializer.Nodes.class)
        @NotNull List<@NotNull @Valid NodeInput> nodes,
        @JsonDeserialize(using = BoundedListDeserializer.Edges.class)
        @NotNull List<@NotNull @Valid EdgeInput> edges) {

    static final int MAX_TITLE = 120;
    static final int MAX_DESCRIPTION = 2000;
    static final int MAX_LABEL = 160;
    static final int MAX_LANGUAGE = 35;
    static final int MAX_ITEMS_PER_NODE = 20;
    static final int MAX_RESOURCES_PER_NODE = 10;
    static final int MAX_ITEMS = 1000;
    static final int MAX_RESOURCES = 600;

    @AssertTrue(message = "A roadmap can have at most " + MAX_ITEMS + " checklist items.")
    public boolean isChecklistTotal() {
        return total(NodeInput::checklist) <= MAX_ITEMS;
    }

    @AssertTrue(message = "A roadmap can have at most " + MAX_RESOURCES + " resources.")
    public boolean isResourceTotal() {
        return total(NodeInput::resources) <= MAX_RESOURCES;
    }

    private long total(Function<NodeInput, List<?>> list) {
        return nodes == null ? 0 : nodes.stream()
                .filter(Objects::nonNull)
                .map(list)
                .filter(Objects::nonNull)
                .mapToLong(List::size)
                .sum();
    }

    /**
     * @param key {@code new:<label>} for a new node, otherwise its key in the base version
     * @param prerequisiteMode left to the graph core, which accepts only {@code ALL}
     */
    // A client may send back the XP it was shown. It is computed here, so theirs is dropped.
    @JsonIgnoreProperties("xpValue")
    record NodeInput(
            @NotNull @Size(max = 64) String key,
            @NotBlank @Size(max = MAX_TITLE) String title,
            @Size(max = MAX_DESCRIPTION) String description,
            @NotNull @Min(1) @Max(20) Integer tier,
            @NotNull @Min(1) @Max(10000) Integer estimatedMinutes,
            @NotNull Boolean requiredGoal,
            @Size(max = 32) String prerequisiteMode,
            @Valid Position position,
            @JsonDeserialize(using = BoundedListDeserializer.Checklist.class)
            @NotNull @Size(max = MAX_ITEMS_PER_NODE) List<@NotNull @Valid ChecklistInput> checklist,
            @JsonDeserialize(using = BoundedListDeserializer.Resources.class)
            @NotNull @Size(max = MAX_RESOURCES_PER_NODE) List<@NotNull @Valid ResourceInput> resources) {

        NodeInput {
            title = PlainText.line(title, MAX_TITLE);
            description = PlainText.block(description, MAX_DESCRIPTION);
            description = description == null || description.isEmpty() ? null : description;
        }
    }

    /** @param key null for a new item, otherwise its key on the same node in the base version */
    record ChecklistInput(
            @Size(max = 64) String key,
            @NotBlank @Size(max = MAX_LABEL) String label,
            @NotNull @Min(1) @Max(10000) Integer estimatedMinutes) {

        ChecklistInput {
            label = PlainText.line(label, MAX_LABEL);
        }
    }

    /** The URL is not cleaned: it is accepted or refused exactly as sent. */
    record ResourceInput(
            @NotNull ResourceKind kind,
            @NotNull @HttpUrl String url,
            @NotBlank @Size(max = MAX_TITLE) String title,
            @NotNull ResourceCost cost,
            @NotBlank @Size(max = MAX_LANGUAGE) String language,
            ResourceLevel level) {

        ResourceInput {
            title = PlainText.line(title, MAX_TITLE);
            language = PlainText.line(language, MAX_LANGUAGE);
        }
    }

    record EdgeInput(@NotNull @Size(max = 64) String from, @NotNull @Size(max = 64) String to) {
    }
}
