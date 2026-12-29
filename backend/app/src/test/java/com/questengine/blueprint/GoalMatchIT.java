package com.questengine.blueprint;

import static com.questengine.ApiClient.assertError;
import static com.questengine.blueprint.TemplateSamples.list;
import static com.questengine.blueprint.TemplateSamples.template;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/** Matching a goal against the catalog (task 2.2.1). */
class GoalMatchIT extends RoadmapApiTest {

    @Autowired
    private TemplateLoader loader;
    @TempDir
    private Path temp;

    private ApiClient ann;

    @BeforeEach
    void aCatalog() throws Exception {
        Map<String, Object> tea = template("tea", 1);
        tea.put("goal", "Learn C++ Today");
        tea.put("aliases", list("CPP basics", "Caf\u00e9 crafts"));
        CatalogFiles files = new CatalogFiles(temp).approved(tea).approved(template("other", 1));
        loader.load(files.location());
        ann = signIn("ann");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Learn C++ Today",
            "  learn   c++\u00a0TODAY\t ",
            "cpp basics",
            "CAFE\u0301 crafts",
            "learn c++\u202e today",
    })
    void theGoalAndItsAliasesMatchWhateverTheirCaseAndSpacing(String goal) throws Exception {
        JsonNode match = match(goal);

        assertThat(match.get("goal").asText()).isEqualTo("Learn C++ Today");
        assertThat(match).isEqualTo(ApiClient.body(ann.get("/api/catalog")).at("/entries/0"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Learn C Today",
            "Learn C++",
            "I want to Learn C++ Today",
            "Learn C++ Today!",
            "tea",
            "Learn%",
            "' OR 1=1 --",
    })
    void aSimilarGoalIsNotAMatch(String goal) throws Exception {
        assertThat(match(goal).isNull()).isTrue();
    }

    @Test
    void aGoalLongerThanAnyNameMatchesNothing() throws Exception {
        assertThat(match("Learn C++ Today " + "x".repeat(1900)).isNull()).isTrue();
    }

    @Test
    void theAnswerHoldsTheMatchAndNothingElse() throws Exception {
        JsonNode answer = ApiClient.body(ann.post("/api/goals/match", Map.of("goal", "Something else")));

        assertThat(answer.fieldNames()).toIterable().containsExactly("match");
    }

    @Test
    void aRetiredEntryOrADeletedRoadmapDoesNotMatch() throws Exception {
        jdbc.sql("UPDATE catalog_entries SET active = false WHERE template_key = 'tea'").update();
        jdbc.sql("UPDATE roadmaps SET deleted_at = now() "
                + "WHERE id = (SELECT roadmap_id FROM catalog_entries WHERE template_key = 'other')").update();

        assertThat(match("CPP basics").isNull()).isTrue();
        assertThat(match("Learn other").isNull()).isTrue();
    }

    @Test
    void aGoalIsNeededAndItsLengthIsLimited() throws Exception {
        for (String goal : new String[] {"", " \n ", "\u202e", "x".repeat(2001)}) {
            assertError(ann.post("/api/goals/match", Map.of("goal", goal)), 400, "VALIDATION_FAILED");
        }
        assertError(ann.post("/api/goals/match", "{}"), 400, "VALIDATION_FAILED");
        assertError(ann.post("/api/goals/match", Map.of("goal", "x", "cached", true)), 400, "MALFORMED_JSON");
    }

    @Test
    void itNeedsASession() throws Exception {
        assertError(new ApiClient(port).post("/api/goals/match", Map.of("goal", "CPP basics")), 401, "UNAUTHORIZED");
    }

    private JsonNode match(String goal) throws Exception {
        var response = ann.post("/api/goals/match", Map.of("goal", goal));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return ApiClient.body(response).get("match");
    }
}
