package com.questengine.blueprint;

import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The curated goals and which of them a user means. */
@Service
public class CatalogService {

    private final CatalogRepository catalog;

    CatalogService(CatalogRepository catalog) {
        this.catalog = catalog;
    }

    /** Everything listed, without paging: the entries are the few goals curated by hand. */
    @Transactional(readOnly = true)
    CatalogResponse list() {
        return new CatalogResponse(catalog.active());
    }

    /**
     * The listed goal that this one names, by its goal or an alias. Only the same words match, whatever their case and
     * spacing: a similar goal is not the same goal.
     */
    @Transactional(readOnly = true)
    Optional<CatalogEntry> match(String goal) {
        String name = PlainText.line(goal, TemplateRules.MAX_GOAL);
        if (name.length() > TemplateRules.MAX_GOAL) {
            return Optional.empty();
        }
        return catalog.activeNamed(TemplateRules.nameKey(name));
    }

    /** The roadmap of the listed goal that this one names, as {@link #match} finds it. */
    @Transactional(readOnly = true)
    public Optional<UUID> matchingRoadmap(String goal) {
        return match(goal).map(CatalogEntry::roadmapId);
    }
}
