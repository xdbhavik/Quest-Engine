package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static com.questengine.ApiClient.body;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.blueprint.CuratedRoadmaps;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

/** Asking for a plan as the application ships: without an approved safety policy there are no plans (task 2.6.1). */
class GenerateOffIT extends SharedPlansTest {

    @TempDir
    private Path temporary;
    @Autowired
    private ApplicationContext context;
    private ApiClient ann;

    @BeforeEach
    void ann() throws Exception {
        ann = signIn("ann");
    }

    @Test
    void nothingIsMadeOrServedFromTheCache() throws Exception {
        entry();

        assertError(generate(Map.of()), 503, "GENERATION_UNAVAILABLE");
        assertError(generate(Map.of("newPlan", true)), 503, "GENERATION_UNAVAILABLE");
        assertError(generate(Map.of("keySource", "OWN", "model", "groq/x")), 503, "GENERATION_UNAVAILABLE");

        for (String table : List.of("generation_jobs", "ai_allowances", "roadmaps", "ai_usage")) {
            assertThat(count(table)).as(table).isZero();
        }
        assertThat(events("SERVED")).isZero();
    }

    @Test
    void theCatalogWorksAllTheSame() throws Exception {
        UUID template = CuratedRoadmaps.load(context, temporary, "rust");

        HttpResponse<String> found = generate(Map.of());

        assertThat(found.statusCode()).isEqualTo(200);
        assertThat(body(found).get("roadmapId").asText()).isEqualTo(template.toString());
        assertError(generate(Map.of("templateDeclined", true)), 503, "GENERATION_UNAVAILABLE");
        assertThat(count("generation_jobs")).isZero();
    }

    private HttpResponse<String> generate(Map<String, Object> more) throws Exception {
        Map<String, Object> ask = new HashMap<>(Map.of("requestKey", UUID.randomUUID().toString(), "topic",
                "Learn Rust", "level", "BEGINNER", "cost", "ANY", "language", "en", "keySource", "OURS"));
        ask.putAll(more);
        return ann.post("/api/roadmaps/generate", ask);
    }
}
