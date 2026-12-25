package com.questengine.blueprint;

import static com.questengine.blueprint.TemplateSamples.approvalOf;
import static com.questengine.blueprint.TemplateSamples.bytes;
import static com.questengine.blueprint.TemplateSamples.item;
import static com.questengine.blueprint.TemplateSamples.list;
import static com.questengine.blueprint.TemplateSamples.listIn;
import static com.questengine.blueprint.TemplateSamples.map;
import static com.questengine.blueprint.TemplateSamples.nodeAt;
import static com.questengine.blueprint.TemplateSamples.resource;
import static com.questengine.blueprint.TemplateSamples.template;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.TestData;
import com.questengine.identity.SystemAccount;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Loading made-up templates into real PostgreSQL (tasks 1.5.6 and 1.5.7). */
@SpringBootTest
@Import(PostgresContainer.class)
@ExtendWith(OutputCaptureExtension.class)
class TemplateLoaderIT {

    private static final List<String> TABLES = List.of("roadmaps", "roadmap_versions", "nodes", "edges",
            "node_checklist_items", "node_resources", "catalog_entries", "catalog_names", "template_versions",
            "node_placement_rules");

    @Autowired
    private TemplateLoader loader;
    @Autowired
    private JdbcClient jdbc;

    @TempDir
    private Path temp;

    private CatalogFiles files;

    @BeforeEach
    void empty() {
        clear();
        files = new CatalogFiles(temp.resolve("catalog"));
    }

    @AfterEach
    void clear() {
        jdbc.sql("DROP TRIGGER IF EXISTS fail_midway ON template_versions").update();
        TestData.truncateRoadmaps(jdbc);
        jdbc.sql("DELETE FROM users").update();
    }

    @Test
    void severalTemplatesLoadWithNothingNamingThem() {
        loader.load("classpath:catalog-fixtures/two-goals/");

        assertThat(jdbc.sql("SELECT template_key || ':' || goal FROM catalog_entries ORDER BY 1")
                .query(String.class).list())
                .containsExactly("bread-baking:Bake bread", "knot-tying:Tie knots");
        assertThat(count("roadmap_versions")).isEqualTo(2);
        assertThat(count("nodes")).isEqualTo(4);
    }

    @Test
    void theLocationAndTheNumberOfFoldersAreLogged(CapturedOutput output) {
        loader.load("classpath:catalog-fixtures/two-goals/");
        loader.load("classpath:no-such-catalog/");

        assertThat(output)
                .contains("Catalog location classpath:catalog-fixtures/two-goals/: 2 template folder(s) found")
                .contains("Catalog location classpath:no-such-catalog/: 0 template folder(s) found");
    }

    @Test
    void theExampleInTheFormatGuideLoads() {
        loader.load(files.approved("sourdough-basics", 1, TemplateSamples.guideExample()).location());

        assertThat(strings("SELECT goal FROM catalog_entries")).containsExactly("Bake sourdough bread");
        assertThat(count("nodes")).isEqualTo(2);
        assertThat(count("node_resources")).isEqualTo(3);
        assertThat(count("node_placement_rules")).isEqualTo(1);
    }

    @Test
    void aFirstLoadStoresTheRoadmapAndItsCatalogEntry() {
        loader.load(files.approved(template("made-up", 1)).location());

        assertThat(row("SELECT * FROM roadmaps"))
                .containsEntry("owner_id", SystemAccount.ID)
                .containsEntry("title", "The made-up path")
                .containsEntry("goal_text", "A made-up roadmap for made-up.")
                .containsEntry("visibility", "PUBLIC");
        Map<String, Object> version = row("SELECT * FROM roadmap_versions");
        assertThat(version).containsEntry("version_no", 1).containsEntry("created_by", "USER")
                .containsEntry("parent_version_id", null);
        assertThat(row("SELECT * FROM roadmaps")).containsEntry("latest_version_id", version.get("id"));
        assertThat(row("SELECT * FROM catalog_entries")).containsEntry("template_key", "made-up")
                .containsEntry("goal", "Learn made-up").containsEntry("active", true);
        assertThat(strings("SELECT name || '|' || name_key FROM catalog_names ORDER BY name_key"))
                .containsExactly("Learn made-up|learn made-up", "made-up basics|made-up basics");
        assertThat(row("SELECT * FROM template_versions"))
                .containsEntry("version_id", version.get("id"))
                .containsEntry("approved_by", "test-reviewer")
                .containsEntry("content_sha256", TemplateApproval.hash(bytes(template("made-up", 1))));
        assertThat(strings("SELECT approved_on || ' ' || links_checked_on FROM template_versions"))
                .containsExactly("2026-01-02 2026-01-01");
        assertThat(row("SELECT * FROM node_placement_rules"))
                .containsEntry("node_key", TemplateKeys.node("made-up", "first"))
                .containsEntry("from_level", "INTERMEDIATE")
                .containsEntry("question", "Have you done the first step?");
        assertThat(strings("SELECT node_key::text FROM nodes ORDER BY title")).containsExactly(
                TemplateKeys.node("made-up", "first").toString(), TemplateKeys.node("made-up", "last").toString());
        assertThat(row("SELECT * FROM edges"))
                .containsEntry("from_node_key", TemplateKeys.node("made-up", "first"))
                .containsEntry("to_node_key", TemplateKeys.node("made-up", "last"));
        assertThat(strings("SELECT checklist_key::text FROM node_checklist_items"))
                .contains(TemplateKeys.item("made-up", "first", "read").toString()).hasSize(2);
        assertThat(count("node_resources")).isEqualTo(2);
    }

    @Test
    void loadingAgainChangesNothing(CapturedOutput output) {
        files.approved(template("made-up", 1));
        loader.load(files.location());
        List<String> before = snapshot();

        loader.load(files.location());

        assertThat(snapshot()).isEqualTo(before);
        assertThat(output).doesNotContain("was not loaded");
    }

    @Test
    void aNewVersionKeepsTheKeysAndTheOldVersion() {
        files.approved(template("made-up", 1));
        loader.load(files.location());
        UUID first = latest();

        Map<String, Object> next = template("made-up", 2);
        next.put("title", "A better path");
        next.put("goal", "Master made-up");
        next.put("aliases", list("made-up in depth"));
        nodeAt(next, 0).put("title", "A renamed step");
        TemplateSamples.<Map<String, Object>>listIn(nodeAt(next, 0), "checklist").add(item("more", "More"));
        loader.load(files.approved(next).location());

        assertThat(latest()).isNotEqualTo(first);
        assertThat(count("roadmaps")).isEqualTo(1);
        assertThat(count("catalog_entries")).isEqualTo(1);
        assertThat(row("SELECT * FROM roadmap_versions WHERE version_no = 2"))
                .containsEntry("parent_version_id", first).containsEntry("id", latest());
        assertThat(row("SELECT * FROM roadmaps")).containsEntry("title", "A better path");
        assertThat(row("SELECT * FROM catalog_entries")).containsEntry("goal", "Master made-up");
        assertThat(strings("SELECT name_key FROM catalog_names ORDER BY 1"))
                .containsExactly("made-up in depth", "master made-up");
        assertThat(jdbc.sql("SELECT count(DISTINCT node_key) FROM nodes").query(Integer.class).single()).isEqualTo(2);
        assertThat(count("nodes")).isEqualTo(4);
        assertThat(strings("SELECT DISTINCT i.checklist_key::text FROM node_checklist_items i "
                + "JOIN nodes n ON n.id = i.node_id WHERE n.node_key = '" + TemplateKeys.node("made-up", "first")
                + "'")).containsExactlyInAnyOrder(TemplateKeys.item("made-up", "first", "read").toString(),
                        TemplateKeys.item("made-up", "first", "more").toString());
        assertThat(strings("SELECT title FROM nodes WHERE version_id = '" + first + "' ORDER BY 1"))
                .containsExactly("Step first", "Step last");
    }

    @Test
    void severalVersionsLoadInOrderOnAnEmptyDatabase() {
        loader.load(files.approved(template("made-up", 1)).approved(template("made-up", 2)).location());

        assertThat(strings("SELECT version_no::text FROM roadmap_versions ORDER BY 1")).containsExactly("1", "2");
        assertThat(row("SELECT * FROM roadmap_versions WHERE version_no = 2")).containsEntry("id", latest());
    }

    @Test
    void anUnapprovedFileIsNotLoaded(CapturedOutput output) {
        loader.load(files.unapproved("made-up", 1, template("made-up", 1)).location());

        assertNothingWritten();
        assertThat(output).contains("made-up/v1.json is not approved yet").doesNotContain("\"ERROR\"");
    }

    @Test
    void anUnapprovedVersionHoldsBackTheOnesAfterIt() {
        files.approved(template("made-up", 1)).unapproved("made-up", 2, template("made-up", 2))
                .approved(template("made-up", 3));

        loader.load(files.location());

        assertThat(strings("SELECT version_no::text FROM roadmap_versions")).containsExactly("1");
    }

    @Test
    void aFileChangedAfterApprovalDoesNotBecomeCurrent(CapturedOutput output) {
        loader.load(files.approved(template("made-up", 1)).location());
        List<String> before = snapshot();
        Map<String, Object> next = template("made-up", 2);
        files.approved(next);
        next.put("title", "Changed after approval");
        files.unapproved("made-up", 2, next);

        loader.load(files.location());

        assertThat(snapshot()).isEqualTo(before);
        assertThat(output).contains("made-up/v2.json was not loaded: it was changed after it was approved");
    }

    @Test
    void aLoadedVersionCannotBeEditedEvenWithANewApproval(CapturedOutput output) {
        loader.load(files.approved(template("made-up", 1)).location());
        List<String> before = snapshot();
        Map<String, Object> edited = template("made-up", 1);
        edited.put("title", "Rewritten");
        files.approved(edited).approved(template("made-up", 2));

        loader.load(files.location());

        assertThat(snapshot()).isEqualTo(before);
        assertThat(output).contains("made-up/v1.json was not loaded: it was changed after it was loaded");
    }

    static Stream<Arguments> invalidTemplates() {
        return Stream.of(
                invalid("CYCLE", t -> nodeAt(t, 0).put("prerequisites", list("last"))),
                invalid("resources[0].url", t -> nodeAt(t, 0).put("resources", list(resource("ftp://x.example")))),
                invalid("Unrecognized field", t -> t.put("colour", "red")),
                invalid("nodes[1].key repeats first", t -> nodeAt(t, 1).put("key", "first")),
                invalid("checklist needs at least one item", t -> nodeAt(t, 1).put("checklist", list())),
                invalid("version must be 1", t -> t.put("version", 7)),
                invalid("template must be the folder name", t -> t.put("template", "elsewhere")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidTemplates")
    void anInvalidTemplateWritesNothingAndIsNamed(String failure, Consumer<Map<String, Object>> change,
            CapturedOutput output) {
        Map<String, Object> template = template("made-up", 1);
        change.accept(template);

        loader.load(files.approved("made-up", 1, template).location());

        assertNothingWritten();
        assertThat(output).contains("made-up/v1.json was not loaded").contains(failure);
    }

    @Test
    void anUnusableApprovalIsNamed(CapturedOutput output) {
        files.approved(template("made-up", 1)).write("made-up/v1.approval.json",
                bytes(map("sha256", "x")));

        loader.load(files.location());

        assertNothingWritten();
        assertThat(output).contains("made-up/v1.approval.json is not usable");
    }

    @Test
    void anOversizedFileWritesNothing(CapturedOutput output) {
        byte[] huge = " ".repeat(TemplateFile.MAX_BYTES + 1).getBytes(StandardCharsets.UTF_8);

        loader.load(files.write("made-up/v1.json", huge).write("made-up/v1.approval.json", approvalOf(huge))
                .location());

        assertNothingWritten();
        assertThat(output).contains("made-up/v1.json was not loaded: the file is larger than");
    }

    @Test
    void aBadTemplateDoesNotBlockAnother(CapturedOutput output) {
        Map<String, Object> bad = template("a-bad", 1);
        bad.remove("title");

        loader.load(files.approved(bad).approved(template("b-good", 1)).location());

        assertThat(strings("SELECT template_key FROM catalog_entries")).containsExactly("b-good");
        assertThat(output).contains("a-bad/v1.json was not loaded");
    }

    @Test
    void aFolderWithABadNameIsNotLoaded(CapturedOutput output) {
        loader.load(files.approved("Bad_Name", 1, template("Bad_Name", 1)).location());

        assertNothingWritten();
        assertThat(output).contains("Catalog folder Bad_Name was not loaded");
    }

    @Test
    void aGapIsAnError(CapturedOutput output) {
        files.approved(template("made-up", 1)).approved(template("made-up", 3));

        loader.load(files.location());

        assertThat(strings("SELECT version_no::text FROM roadmap_versions")).containsExactly("1");
        assertThat(output).contains("made-up/v2.json is missing");
    }

    @Test
    void aMissingFirstVersionLoadsNothing(CapturedOutput output) {
        loader.load(files.approved(template("made-up", 2)).location());

        assertNothingWritten();
        assertThat(output).contains("made-up/v1.json is missing");
    }

    @Test
    void twoTemplatesCannotAnswerToTheSameName(CapturedOutput output) {
        Map<String, Object> other = template("b-second", 1);
        other.put("aliases", list("  A-FIRST   Basics "));
        files.approved(template("a-first", 1)).approved(other).approved(template("c-third", 1));

        loader.load(files.location());

        assertThat(strings("SELECT template_key FROM catalog_entries ORDER BY 1"))
                .containsExactly("a-first", "c-third");
        assertThat(count("roadmaps")).isEqualTo(2);
        assertThat(count("roadmap_versions")).isEqualTo(2);
        assertThat(output).contains("b-second/v1.json was not loaded: another template has its goal");
    }

    @Test
    void aNewVersionThatTakesAnotherNameKeepsTheLastGoodOne() {
        loader.load(files.approved(template("a-first", 1)).approved(template("b-second", 1)).location());
        List<String> before = snapshot();
        Map<String, Object> next = template("b-second", 2);
        next.put("goal", "learn A-FIRST");

        loader.load(files.approved(next).location());

        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void windowsLineEndingsDoNotVoidAnApproval(CapturedOutput output) {
        byte[] unix = bytes(template("made-up", 1));
        byte[] windows = new String(unix, StandardCharsets.UTF_8).replace("\r\n", "\n").replace("\n", "\r\n")
                .getBytes(StandardCharsets.UTF_8);
        byte[] plain = new String(windows, StandardCharsets.UTF_8).replace("\r\n", "\n")
                .getBytes(StandardCharsets.UTF_8);
        files.write("made-up/v1.json", windows).write("made-up/v1.approval.json", approvalOf(plain));

        loader.load(files.location());
        assertThat(count("roadmap_versions")).isEqualTo(1);
        loader.load(files.write("made-up/v1.json", plain).location());

        assertThat(count("roadmap_versions")).isEqualTo(1);
        assertThat(output).doesNotContain("was not loaded");
    }

    @Test
    void aFailureMidwayLeavesNothingBehind() {
        jdbc.sql("CREATE OR REPLACE FUNCTION fail_midway() RETURNS trigger LANGUAGE plpgsql AS "
                + "'BEGIN RAISE EXCEPTION ''made to fail''; END'").update();
        jdbc.sql("CREATE TRIGGER fail_midway BEFORE INSERT ON template_versions FOR EACH ROW "
                + "EXECUTE FUNCTION fail_midway()").update();
        files.approved(template("made-up", 1));

        // A database failure is not a bad template: it stops the load, and so startup.
        assertThatThrownBy(() -> loader.load(files.location())).isInstanceOf(DataAccessException.class);

        assertNothingWritten();
        jdbc.sql("DROP TRIGGER fail_midway ON template_versions").update();
        loader.load(files.location());
        assertThat(count("roadmap_versions")).isEqualTo(1);
    }

    @Test
    void anOlderInstanceNeverMovesARoadmapBack(CapturedOutput output) {
        CatalogFiles older = new CatalogFiles(temp.resolve("older")).approved(template("made-up", 1));
        Map<String, Object> next = template("made-up", 2);
        next.put("goal", "Master made-up");
        loader.load(files.approved(template("made-up", 1)).approved(next).location());
        List<String> before = snapshot();

        loader.load(older.location());

        assertThat(snapshot()).isEqualTo(before);
        assertThat(output).doesNotContain("was not loaded");
    }

    @Test
    void aRetiredEntryStaysRetiredAfterANewVersion() {
        loader.load(files.approved(template("made-up", 1)).location());
        jdbc.sql("UPDATE catalog_entries SET active = false").update();

        loader.load(files.approved(template("made-up", 2)).location());

        assertThat(count("roadmap_versions")).isEqualTo(2);
        assertThat(row("SELECT * FROM catalog_entries")).containsEntry("active", false);
    }

    private static Arguments invalid(String failure, Consumer<Map<String, Object>> change) {
        return Arguments.of(failure, change);
    }

    private void assertNothingWritten() {
        TABLES.forEach(table -> assertThat(count(table)).as(table).isZero());
    }

    /** Every row of the catalog and blueprint tables, so that any write shows. */
    private List<String> snapshot() {
        return TABLES.stream()
                .flatMap(table -> strings("SELECT '" + table + " ' || to_jsonb(t)::text FROM " + table
                        + " t ORDER BY 1").stream())
                .toList();
    }

    private UUID latest() {
        return jdbc.sql("SELECT latest_version_id FROM roadmaps").query(UUID.class).single();
    }

    private int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }

    private Map<String, Object> row(String sql) {
        return jdbc.sql(sql).query().singleRow();
    }

    private List<String> strings(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }
}
