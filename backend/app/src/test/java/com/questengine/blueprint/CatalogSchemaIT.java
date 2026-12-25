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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The keys and checks of the catalog tables on real PostgreSQL. */
@SpringBootTest
@Import(PostgresContainer.class)
class CatalogSchemaIT {

    private static final String HASH = "0123456789abcdef".repeat(4);

    @Autowired
    private JdbcClient jdbc;

    private UUID owner;
    private UUID roadmap;
    private UUID version;
    private UUID nodeKey;
    private UUID entry;

    @BeforeEach
    void rows() {
        clear();
        owner = id("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes, role) "
                + "VALUES ('s@example.com', 'curator', '{noop}x', 'UTC', 60, 'SYSTEM') RETURNING id");
        roadmap = roadmap();
        version = id("INSERT INTO roadmap_versions (roadmap_id, version_no, created_by) VALUES (?, 1, 'USER') "
                + "RETURNING id", roadmap);
        nodeKey = UUID.randomUUID();
        jdbc.sql("INSERT INTO nodes (version_id, node_key, title, tier, estimated_minutes, xp_value, "
                + "is_required_goal) VALUES (?, ?, 't', 1, 10, 5, false)").params(version, nodeKey).update();
        entry = entry("first", roadmap);
    }

    @AfterEach
    void clear() {
        TestData.truncateRoadmaps(jdbc);
        jdbc.sql("DELETE FROM users").update();
    }

    @Test
    void anEntryStartsActive() {
        Map<String, Object> row = jdbc.sql("SELECT * FROM catalog_entries").query().singleRow();
        assertThat(row).containsEntry("active", true);
        assertThat(row.get("created_at")).isNotNull();
        assertThat(row.get("updated_at")).isNotNull();
    }

    @Test
    void anEntryHasItsOwnTemplateKeyAndRoadmap() {
        UUID other = roadmap();
        String insert = "INSERT INTO catalog_entries (template_key, goal, roadmap_id) VALUES (?, 'g', ?)";

        refused("catalog_entries_template_key_key", insert, "first", other);
        refused("catalog_entries_roadmap_key", insert, "second", roadmap);
        refused("catalog_entries_roadmap_fk", insert, "second", UUID.randomUUID());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Upper", "a b", "a_b", "a/b", "é"})
    void aTemplateKeyIsAPlainFolderName(String key) {
        refused("catalog_entries_template_key_format",
                "INSERT INTO catalog_entries (template_key, goal, roadmap_id) VALUES (?, 'g', ?)", key, roadmap());
    }

    @Test
    void aNameBelongsToOneEntry() {
        UUID other = entry("second", roadmap());
        String insert = "INSERT INTO catalog_names (entry_id, name, name_key) VALUES (?, ?, ?)";
        jdbc.sql(insert).params(entry, "A Goal", "a goal").update();

        refused("catalog_names_name_key_key", insert, other, "a goal", "a goal");
        refused("catalog_names_name_key_key", insert, entry, "A GOAL", "a goal");
        refused("catalog_names_entry_fk", insert, UUID.randomUUID(), "x", "x");
    }

    @Test
    void aVersionIsApprovedOnceWithAHash() {
        String insert = "INSERT INTO template_versions (version_id, content_sha256, approved_by, approved_on, "
                + "links_checked_on) VALUES (?, ?, 'me', '2026-01-02', '2026-01-01')";
        refused("template_versions_sha256_format", insert, version, HASH.substring(1));
        refused("template_versions_sha256_format", insert, version, HASH.toUpperCase());
        refused("template_versions_version_fk", insert, UUID.randomUUID(), HASH);

        jdbc.sql(insert).params(version, HASH).update();

        refused("template_versions_version_key", insert, version, HASH);
    }

    @Test
    void aPlacementRuleBelongsToOneNodeOfItsVersion() {
        String insert = "INSERT INTO node_placement_rules (version_id, node_key, from_level, question) "
                + "VALUES (?, ?, ?, 'q')";
        refused("node_placement_rules_level_known", insert, version, nodeKey, "EXPERT");
        refused("node_placement_rules_node_fk", insert, version, UUID.randomUUID(), "BEGINNER");

        jdbc.sql(insert).params(version, nodeKey, "ADVANCED").update();

        refused("node_placement_rules_node_key", insert, version, nodeKey, "BEGINNER");
    }

    @Test
    void onlyTheThreeRolesExist() {
        refused("users_role_known", "UPDATE users SET role = 'ROOT'");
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

    private UUID entry(String key, UUID of) {
        return id("INSERT INTO catalog_entries (template_key, goal, roadmap_id) VALUES (?, 'g', ?) RETURNING id",
                key, of);
    }
}
