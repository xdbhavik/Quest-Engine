package com.questengine.blueprint;

import static com.questengine.blueprint.TemplateSamples.bytes;
import static com.questengine.blueprint.TemplateSamples.item;
import static com.questengine.blueprint.TemplateSamples.list;
import static com.questengine.blueprint.TemplateSamples.listIn;
import static com.questengine.blueprint.TemplateSamples.map;
import static com.questengine.blueprint.TemplateSamples.node;
import static com.questengine.blueprint.TemplateSamples.nodeAt;
import static com.questengine.blueprint.TemplateSamples.resource;
import static com.questengine.blueprint.TemplateSamples.template;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/** The format and the gates of a template. Every template here is made up. */
class TemplateRulesTest {

    private static final TemplateRules RULES = TemplateSamples.rules();

    @Test
    void aGoodTemplatePasses() {
        Map<String, Object> template = template("made-up", 1);
        template.put("goal", "  Learn   Made Up  ");
        template.put("aliases", list("MADE-UP basics", "Cafe\u0301 made up"));
        nodeAt(template, 0).put("title", " Step\u0000 one\u202E ");

        TemplateRules.Checked checked = check(template);

        assertThat(checked.goal()).isEqualTo("Learn   Made Up");
        assertThat(checked.names()).extracting(TemplateRules.Name::key)
                .containsExactly("learn made up", "made-up basics", "caf\u00e9 made up");
        assertThat(checked.names()).extracting(TemplateRules.Name::name).element(2).isEqualTo("Caf\u00e9 made up");
        assertThat(checked.draft().nodes().get(0).title()).isEqualTo("Step one");
        assertThat(checked.draft().edges()).containsExactly(new DraftRequest.EdgeInput("first", "last"));
        assertThat(checked.nodeKeys()).containsEntry("first", TemplateKeys.node("made-up", "first"));
        assertThat(checked.draft().nodes().get(0).checklist().get(0).key())
                .isEqualTo(TemplateKeys.item("made-up", "first", "read").toString());
        assertThat(checked.placements()).containsExactly(new TemplateRules.PlacementRule(
                TemplateKeys.node("made-up", "first"), StartingLevel.INTERMEDIATE, "Have you done the first step?"));
    }

    static Stream<Arguments> invalidTemplates() {
        return Stream.of(
                bad("template must be the folder name", t -> t.put("template", "other")),
                bad("template must be the folder name", t -> t.remove("template")),
                bad("version must be 1", t -> t.put("version", 2)),
                bad("version must be 1", t -> t.remove("version")),
                bad("goal is required", t -> t.put("goal", " ")),
                bad("goal is required", t -> t.put("goal", "g".repeat(121))),
                bad("aliases is required", t -> t.remove("aliases")),
                bad("aliases is required", t -> t.put("aliases", list(numbered(21)))),
                bad("aliases[0] is required", t -> t.put("aliases", list(""))),
                bad("aliases[0] is required", t -> t.put("aliases", list((String) null))),
                bad("aliases[0] repeats another name", t -> t.put("aliases", list("  LEARN   made-up "))),
                bad("aliases[1] repeats another name", t -> t.put("aliases", list("one two", "One\u00a0Two"))),
                bad("goal is too long once in lowercase", t -> t.put("goal", "\u0130".repeat(70))),
                bad("title is required", t -> t.remove("title")),
                bad("title is required", t -> t.put("title", "t".repeat(121))),
                bad("summary is required", t -> t.put("summary", "")),
                bad("summary is required", t -> t.put("summary", "s".repeat(2001))),
                bad("nodes is required", t -> t.remove("nodes")),
                bad("nodes is required", t -> t.put("nodes", list())),
                bad("nodes is required", t -> t.put("nodes", many(201))),
                bad("nodes[0] must not be null", t -> listIn(t, "nodes").set(0, null)),
                bad("nodes[0].prerequisites is required", t -> nodeAt(t, 0).remove("prerequisites")),
                bad("nodes[0].prerequisites is required", t -> nodeAt(t, 0).put("prerequisites", list((String) null))),
                bad("nodes[0].checklist is required", t -> nodeAt(t, 0).remove("checklist")),
                bad("nodes[0].checklist is required",
                        t -> nodeAt(t, 0).put("checklist", list(items(21)))),
                bad("nodes[0].resources is required", t -> nodeAt(t, 0).remove("resources")),
                bad("at most 1000 prerequisites", t -> t.put("nodes", manyLinks())),
                bad("nodes[0].key must be", t -> nodeAt(t, 0).put("key", "Not A Key")),
                bad("nodes[0].key must be", t -> nodeAt(t, 0).put("key", "a/b")),
                bad("nodes[0].key must be", t -> nodeAt(t, 0).remove("key")),
                bad("nodes[1].key repeats first", t -> nodeAt(t, 1).put("key", "first")),
                bad("nodes[1].prerequisites[1] repeats first",
                        t -> nodeAt(t, 1).put("prerequisites", list("first", "first"))),
                bad("MISSING_ENDPOINT", t -> nodeAt(t, 1).put("prerequisites", list("first", "ghost"))),
                bad("CYCLE", t -> nodeAt(t, 0).put("prerequisites", list("last"))),
                bad("SELF_EDGE", t -> nodeAt(t, 1).put("prerequisites", list("first", "last"))),
                bad("NO_TERMINAL_GOAL", t -> nodeAt(t, 1).put("requiredGoal", false)),
                bad("NO_PATH_TO_GOAL", t -> nodeAt(t, 1).put("prerequisites", list())),
                bad("nodes[0].description is required", t -> nodeAt(t, 0).remove("description")),
                bad("nodes[0].description is required", t -> nodeAt(t, 0).put("description", "  ")),
                bad("nodes[0].description", t -> nodeAt(t, 0).put("description", "d".repeat(2001))),
                bad("nodes[0].title", t -> nodeAt(t, 0).put("title", "")),
                bad("nodes[0].tier", t -> nodeAt(t, 0).put("tier", 0)),
                bad("nodes[0].tier", t -> nodeAt(t, 0).remove("tier")),
                bad("nodes[0].estimatedMinutes", t -> nodeAt(t, 0).put("estimatedMinutes", 10001)),
                bad("nodes[0].estimatedMinutes", t -> nodeAt(t, 0).remove("estimatedMinutes")),
                bad("nodes[0].requiredGoal", t -> nodeAt(t, 0).remove("requiredGoal")),
                bad("nodes[0].checklist needs at least one item", t -> nodeAt(t, 0).put("checklist", list())),
                bad("nodes[0].checklist[0].key must be",
                        t -> nodeAt(t, 0).put("checklist", list(item("No", "x")))),
                bad("nodes[0].checklist[1].key repeats read",
                        t -> nodeAt(t, 0).put("checklist", list(item("read", "a"), item("read", "b")))),
                bad("nodes[0].checklist[0].label", t -> nodeAt(t, 0).put("checklist", list(item("read", " ")))),
                bad("nodes[0].resources needs at least one", t -> nodeAt(t, 0).put("resources", list())),
                bad("nodes[0].resources[1].url is used twice", t -> nodeAt(t, 0).put("resources",
                        list(resource("https://example.com/a"), resource("https://example.com/a")))),
                bad("nodes[0].resources[0].url", t -> resourceOf(t).put("url", "javascript:alert(1)")),
                bad("nodes[0].resources[0].url", t -> resourceOf(t).put("url", "https://user@example.com/")),
                bad("nodes[0].resources[0].url", t -> resourceOf(t).remove("url")),
                bad("nodes[0].resources[0].kind", t -> resourceOf(t).remove("kind")),
                bad("nodes[0].resources[0].cost", t -> resourceOf(t).remove("cost")),
                bad("nodes[0].resources[0].language", t -> resourceOf(t).put("language", "")),
                bad("nodes[0].resources[0].title", t -> resourceOf(t).remove("title")),
                bad("placement is not allowed on a required goal", t -> nodeAt(t, 1).put("placement",
                        map("from", "ADVANCED", "question", "q"))),
                bad("nodes[0].placement.from is required",
                        t -> nodeAt(t, 0).put("placement", map("question", "q"))),
                bad("nodes[0].placement.question is required",
                        t -> nodeAt(t, 0).put("placement", map("from", "BEGINNER"))),
                bad("nodes[0].placement.question is required",
                        t -> nodeAt(t, 0).put("placement", map("from", "BEGINNER", "question", "q".repeat(301)))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidTemplates")
    void anInvalidTemplateIsRefusedWithItsFailure(String expected, Consumer<Map<String, Object>> change) {
        Map<String, Object> template = template("made-up", 1);
        change.accept(template);

        assertThatThrownBy(() -> check(template))
                .isInstanceOf(TemplateException.class).hasMessageContaining(expected);
    }

    /** first, middle and last in a chain, the first two creditable from the given levels. */
    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
            "BEGINNER, BEGINNER, true",
            "BEGINNER, ADVANCED, true",
            "INTERMEDIATE, INTERMEDIATE, true",
            "ADVANCED, INTERMEDIATE, false",
            "INTERMEDIATE, BEGINNER, false",
            "-, ADVANCED, false",
    })
    void creditNeverSkipsAPrerequisite(String first, String middle, boolean passes) {
        Map<String, Object> template = template("made-up", 1);
        Map<String, Object> step = node("middle", false);
        step.put("prerequisites", list("first"));
        step.put("placement", map("from", middle, "question", "q"));
        listIn(template, "nodes").add(1, step);
        nodeAt(template, 2).put("prerequisites", list("middle"));
        if (first == null) {
            nodeAt(template, 0).remove("placement");
        } else {
            nodeAt(template, 0).put("placement", map("from", first, "question", "q"));
        }

        if (passes) {
            assertThat(check(template).placements()).hasSize(2);
        } else {
            assertThatThrownBy(() -> check(template)).hasMessageContaining("its prerequisite first must be creditable");
        }
    }

    static Stream<Arguments> malformedFiles() {
        String good = new String(bytes(template("made-up", 1)), StandardCharsets.UTF_8);
        return Stream.of(
                Arguments.of("Unrecognized field", good.replaceFirst("\\{", "{\"colour\":\"red\",")),
                Arguments.of("Unrecognized field",
                        good.replace("\"cost\" : \"FREE\"", "\"cost\" : \"FREE\", \"price\" : 1")),
                Arguments.of("Duplicate field", good.replaceFirst("\\{", "{\"version\":1,")),
                Arguments.of("Trailing token", good + " {}"),
                Arguments.of("version", good.replace("\"version\" : 1", "\"version\" : \"1\"")),
                Arguments.of("tier", good.replace("\"tier\" : 1", "\"tier\" : 1.5")),
                Arguments.of("tier", good.replace("\"tier\" : 1", "\"tier\" : \"\"")),
                Arguments.of("title", good.replace("\"title\" : \"Guide\"", "\"title\" : 5")),
                Arguments.of("requiredGoal", good.replace("\"requiredGoal\" : true", "\"requiredGoal\" : \"true\"")),
                Arguments.of("from", good.replace("\"INTERMEDIATE\"", "1")),
                Arguments.of("from", good.replace("\"INTERMEDIATE\"", "\"EXPERT\"")),
                Arguments.of("kind", good.replace("\"DOC\"", "\"doc\"")),
                Arguments.of("not valid", "[]"),
                Arguments.of("not valid", good.substring(0, good.length() / 2)),
                Arguments.of("must hold a JSON object", "null"),
                Arguments.of("not valid", "[".repeat(100_000)));
    }

    @ParameterizedTest
    @MethodSource("malformedFiles")
    void aMalformedFileIsRefused(String expected, String content) {
        assertThatThrownBy(() -> TemplateFile.parse(content.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(TemplateException.class).hasMessageContaining(expected);
    }

    @Test
    void aFileOverTheLimitIsNotParsed() {
        byte[] file = new byte[TemplateFile.MAX_BYTES + 1];

        assertThatThrownBy(() -> TemplateFile.parse(file)).hasMessageContaining("larger than");
    }

    /** Putting a long run of combining marks in order takes quadratic time, so it must not be tried. */
    @Test
    void hugeTextIsRefusedQuickly() {
        String marks = "a" + "\u0316\u0301".repeat(300_000);
        Map<String, Object> template = template("made-up", 1);
        template.put("goal", marks);
        template.put("aliases", list(marks));
        template.put("summary", marks);

        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> assertThatThrownBy(() -> check(template))
                .hasMessageContaining("goal is required").hasMessageContaining("aliases[0]"));
    }

    private static TemplateRules.Checked check(Map<String, Object> template) {
        return RULES.check(TemplateFile.parse(bytes(template)), "made-up", 1);
    }

    private static Arguments bad(String expected, Consumer<Map<String, Object>> change) {
        return Arguments.of(expected, change);
    }

    private static Map<String, Object> resourceOf(Map<String, Object> template) {
        return TemplateSamples.<Map<String, Object>>listIn(nodeAt(template, 0), "resources").get(0);
    }

    private static String[] numbered(int count) {
        return java.util.stream.IntStream.range(0, count).mapToObj(i -> "name " + i).toArray(String[]::new);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object>[] items(int count) {
        return java.util.stream.IntStream.range(0, count).mapToObj(i -> item("item-" + i, "x"))
                .toArray(Map[]::new);
    }

    private static List<Map<String, Object>> many(int count) {
        return java.util.stream.IntStream.range(0, count).mapToObj(i -> node("n" + i, true)).toList();
    }

    /** 200 nodes whose prerequisites add up to more than a graph may have. */
    private static List<Map<String, Object>> manyLinks() {
        List<Map<String, Object>> nodes = many(200);
        nodes.forEach(node -> node.put("prerequisites", list("n0", "n1", "n2", "n3", "n4", "n5")));
        return nodes;
    }
}
