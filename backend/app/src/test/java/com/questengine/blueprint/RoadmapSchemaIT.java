package com.questengine.blueprint;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.TestData;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The keys and checks of the blueprint tables on real PostgreSQL, migrated from empty. */
@SpringBootTest
@Import(PostgresContainer.class)
class RoadmapSchemaIT {

    @Autowired
    private JdbcClient jdbc;

    private UUID owner;
    private UUID roadmap;
    private UUID version;
    private UUID node;
    private UUID first;
    private UUID second;

    @BeforeEach
    void graph() {
        clear();
        owner = id("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                + "VALUES ('a@example.com', 'ann', '{noop}x', 'UTC', 60) RETURNING id");
        roadmap = roadmap();
        version = version(roadmap, 1);
        first = UUID.randomUUID();
        second = UUID.randomUUID();
        node = node(version, first);
        node(version, second);
    }

    /** Other test classes share the database and delete users, which roadmaps would block. */
    @AfterEach
    void clear() {
        TestData.truncateRoadmaps(jdbc);
        jdbc.sql("DELETE FROM users").update();
    }

    @Test
    void aRoadmapStartsPrivateWithoutAVersion() {
        Map<String, Object> row = jdbc.sql("SELECT * FROM roadmaps").query().singleRow();
        assertThat(row).containsEntry("visibility", "PRIVATE")
                .containsEntry("latest_version_id", null)
                .containsEntry("deleted_at", null);
        assertThat(row.get("created_at")).isNotNull();
        assertThat(row.get("updated_at")).isNotNull();
    }

    @Test
    void allThreeVisibilityTiersCanBeStoredAndNoOther() {
        for (String tier : new String[] {"UNLISTED", "PUBLIC", "PRIVATE"}) {
            jdbc.sql("UPDATE roadmaps SET visibility = ?").param(tier).update();
        }
        refused("roadmaps_visibility_known", "UPDATE roadmaps SET visibility = 'SECRET'");
    }

    @Test
    void shareTokensAreUnique() {
        UUID other = roadmap();
        jdbc.sql("UPDATE roadmaps SET share_token = 'token' WHERE id = ?").param(roadmap).update();
        refused("roadmaps_share_token_key", "UPDATE roadmaps SET share_token = 'token' WHERE id = ?", other);
    }

    @Test
    void aRoadmapNeedsAnExistingOwner() {
        refused("roadmaps_owner_fk", "INSERT INTO roadmaps (owner_id, title) VALUES (?, 't')", UUID.randomUUID());
        refused("roadmaps_owner_fk", "DELETE FROM users");
    }

    @Test
    void aForkOutlivesItsSource() {
        UUID fork = roadmap();
        UUID source = roadmap();
        jdbc.sql("UPDATE roadmaps SET forked_from_roadmap_id = ? WHERE id = ?").params(source, fork).update();
        jdbc.sql("DELETE FROM roadmaps WHERE id = ?").param(source).update();
        assertThat(jdbc.sql("SELECT forked_from_roadmap_id FROM roadmaps WHERE id = ?").param(fork)
                .query().singleRow()).containsEntry("forked_from_roadmap_id", null);
    }

    @Test
    void versionNumbersAreUniqueInARoadmapAndStartAtOne() {
        refused("roadmap_versions_number_key",
                "INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) VALUES (?, 1, 'USER')", roadmap);
        refused("roadmap_versions_number_positive",
                "INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) VALUES (?, 0, 'USER')", roadmap);
        refused("roadmap_versions_created_by_known",
                "INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) VALUES (?, 2, 'ADMIN')", roadmap);
        assertThat(version(roadmap(), 1)).isNotNull();
    }

    @Test
    void theLatestAndParentVersionsBelongToTheSameRoadmap() {
        UUID other = roadmap();
        UUID foreign = version(other, 1);

        refused("roadmaps_latest_version_fk", "UPDATE roadmaps SET latest_version_id = ? WHERE id = ?",
                foreign, roadmap);
        refused("roadmap_versions_parent_fk", "INSERT INTO roadmap_versions "
                + "(roadmap_id, version_no, parent_version_id, created_by) VALUES (?, 2, ?, 'USER')",
                roadmap, foreign);

        assertThat(jdbc.sql("UPDATE roadmaps SET latest_version_id = ? WHERE id = ?").params(version, roadmap)
                .update()).isOne();
    }

    @Test
    void nodeKeysAreUniqueInAVersionAndReusableInAnother() {
        refused("nodes_key_per_version_key", nodeInsert(1, 10, 5), version, first);
        assertThat(node(version(roadmap, 2), first)).isNotNull();
    }

    @ParameterizedTest
    @CsvSource({
            "0, 10, 5, nodes_tier_range",
            "21, 10, 5, nodes_tier_range",
            "1, 0, 5, nodes_estimated_minutes_range",
            "1, 10001, 5, nodes_estimated_minutes_range",
            "1, 10, 4, nodes_xp_value_range",
            "1, 10, 101, nodes_xp_value_range",
    })
    void nodeNumbersHaveRanges(int tier, int minutes, int xp, String constraint) {
        refused(constraint, nodeInsert(tier, minutes, xp), version, UUID.randomUUID());
    }

    @Test
    void edgesAreUniqueAndJoinTwoNodesOfTheirVersion() {
        String insert = "INSERT INTO edges (version_id, from_node_key, to_node_key) VALUES (?, ?, ?)";
        jdbc.sql(insert).params(version, first, second).update();
        UUID elsewhere = UUID.randomUUID();
        node(version(roadmap, 2), elsewhere);

        refused("edges_link_key", insert, version, first, second);
        refused("edges_not_to_itself", insert, version, first, first);
        refused("edges_from_node_fk", insert, version, elsewhere, second);
        refused("edges_to_node_fk", insert, version, first, elsewhere);
    }

    @Test
    void checklistKeysAreUniquePerNode() {
        UUID key = UUID.randomUUID();
        String insert = "INSERT INTO node_checklist_items "
                + "(node_id, checklist_key, label, sort_order, estimated_minutes) VALUES (?, ?, 'l', 0, ?)";
        jdbc.sql(insert).params(node, key, 5).update();

        refused("node_checklist_items_key_per_node_key", insert, node, key, 5);
        refused("node_checklist_items_node_fk", insert, UUID.randomUUID(), key, 5);
        refused("node_checklist_items_minutes_range", insert, node, UUID.randomUUID(), 0);
    }

    @ParameterizedTest
    @CsvSource({
            "DOC, ftp://example.com, FREE, , node_resources_url_scheme",
            "DOC, javascript:alert(1), FREE, , node_resources_url_scheme",
            "BOOK, https://example.com, FREE, , node_resources_kind_known",
            "DOC, https://example.com, CHEAP, , node_resources_cost_known",
            "DOC, https://example.com, FREE, EXPERT, node_resources_level_known",
    })
    void resourcesHaveKnownValuesAndWebAddresses(String kind, String url, String cost, String level,
            String constraint) {
        refused(constraint, "INSERT INTO node_resources (node_id, kind, url, title, cost, language, level, "
                + "sort_order) VALUES (?, ?, ?, 't', ?, 'en', ?, 0)", node, kind, url, cost, level);
    }

    private void refused(String constraint, String sql, Object... params) {
        assertThatThrownBy(() -> jdbc.sql(sql).params(params).update())
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining(constraint);
    }

    private UUID id(String sql, Object... params) {
        return jdbc.sql(sql).params(params).query(UUID.class).single();
    }

    private UUID roadmap() {
        return id("INSERT INTO roadmaps (owner_id, title) VALUES (?, 't') RETURNING id", owner);
    }

    private UUID version(UUID of, int number) {
        return id("INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) VALUES (?, ?, 'USER') "
                + "RETURNING id", of, number);
    }

    private UUID node(UUID of, UUID key) {
        return id(nodeInsert(1, 10, 5) + " RETURNING id", of, key);
    }

    private static String nodeInsert(int tier, int minutes, int xp) {
        return "INSERT INTO nodes (version_id, node_key, title, tier, estimated_minutes, xp_value, is_required_goal) "
                + "VALUES (?, ?, 't', " + tier + ", " + minutes + ", " + xp + ", false)";
    }
}
