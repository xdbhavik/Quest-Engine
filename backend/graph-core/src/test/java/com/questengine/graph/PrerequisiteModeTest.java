package com.questengine.graph;

import static com.questengine.graph.GraphFailureCode.UNSUPPORTED_PREREQUISITE_MODE;
import static com.questengine.graph.TestGraphs.DEFAULTS;
import static com.questengine.graph.TestGraphs.failures;
import static com.questengine.graph.TestGraphs.graph;
import static com.questengine.graph.TestGraphs.keys;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PrerequisiteModeTest {

    private static GraphNode withMode(String key, boolean goal, String mode) {
        return new GraphNode(key, 10, goal, mode);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ANY", "ONE_OF", "all", "", " "})
    void otherModesAreRefused(String mode) {
        SkillGraph graph = graph(List.of(withMode("a", false, "ALL"), withMode("b", true, mode)), "a>b");

        assertThat(keys(graph, UNSUPPORTED_PREREQUISITE_MODE)).containsExactly(List.of("b"));
    }

    @Test
    void aNodeWithNoPrerequisiteIsCheckedToo() {
        SkillGraph graph = graph(List.of(withMode("root", false, "ANY"), withMode("end", true, "ANY")), "root>end");

        assertThat(keys(graph, UNSUPPORTED_PREREQUISITE_MODE)).containsExactly(List.of("end", "root"));
    }

    @Test
    void allAndAMissingModePass() {
        SkillGraph graph = graph(List.of(withMode("a", false, "ALL"), withMode("b", true, null)), "a>b");

        assertThat(GraphValidator.validate(graph, DEFAULTS)).isInstanceOf(ValidationResult.Valid.class);
    }

    @Test
    void theMessageDoesNotRepeatTheValue() {
        SkillGraph graph = graph(List.of(withMode("a", true, "<script>secret</script>")));

        assertThat(failures(graph)).singleElement()
                .satisfies(failure -> assertThat(failure.message()).doesNotContain("secret", "<"));
    }
}
