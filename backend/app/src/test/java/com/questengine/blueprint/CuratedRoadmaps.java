package com.questengine.blueprint;

import java.nio.file.Path;
import java.util.Map;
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
        return load(context, temporary, name, TemplateSamples.template(name, 1));
    }

    /**
     * A wider made-up template, for rehearsing how plans differ: {@code basics} (30 minutes, may be credited from
     * INTERMEDIATE) leads to {@code practice} (45), and {@code practice} and {@code tools} (15, open from the start)
     * lead to the required goal, {@code project} (30). Each title is {@code Step <key>}.
     *
     * @return the roadmap's ID
     */
    public static UUID branching(ApplicationContext context, Path temporary, String name) {
        Map<String, Object> basics = TemplateSamples.node("basics", false);
        basics.put("placement",
                TemplateSamples.map("from", "INTERMEDIATE", "question", "Have you done the basics?"));
        Map<String, Object> tools = TemplateSamples.node("tools", false);
        tools.put("estimatedMinutes", 15);
        Map<String, Object> practice = TemplateSamples.node("practice", false);
        practice.put("estimatedMinutes", 45);
        practice.put("prerequisites", TemplateSamples.list("basics"));
        Map<String, Object> project = TemplateSamples.node("project", true);
        project.put("prerequisites", TemplateSamples.list("practice", "tools"));
        Map<String, Object> template = TemplateSamples.template(name, 1);
        template.put("nodes", TemplateSamples.list(basics, tools, practice, project));
        return load(context, temporary, name, template);
    }

    private static UUID load(ApplicationContext context, Path temporary, String name, Map<String, Object> template) {
        CatalogFiles files = new CatalogFiles(temporary).approved(template);
        context.getBean(TemplateLoader.class).load(files.location());
        return context.getBean(JdbcClient.class)
                .sql("SELECT roadmap_id FROM catalog_entries WHERE template_key = ?")
                .param(name)
                .query(UUID.class)
                .single();
    }
}
