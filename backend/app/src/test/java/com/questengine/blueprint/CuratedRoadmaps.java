package com.questengine.blueprint;

import java.nio.file.Path;
import java.util.UUID;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Loads the made-up catalog template through the real loader, for tests of other modules. */
public final class CuratedRoadmaps {

    private CuratedRoadmaps() {
    }

    /**
     * A first step that may be credited from INTERMEDIATE, then the required goal that needs it, each of 30 minutes with
     * one free English beginner resource.
     *
     * @return the roadmap's ID
     */
    public static UUID load(ApplicationContext context, Path temporary, String name) {
        CatalogFiles files = new CatalogFiles(temporary).approved(TemplateSamples.template(name, 1));
        context.getBean(TemplateLoader.class).load(files.location());
        return context.getBean(JdbcClient.class)
                .sql("SELECT roadmap_id FROM catalog_entries WHERE template_key = ?")
                .param(name)
                .query(UUID.class)
                .single();
    }
}
