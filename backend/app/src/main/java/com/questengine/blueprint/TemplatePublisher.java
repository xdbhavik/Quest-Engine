package com.questengine.blueprint;

import com.questengine.identity.SystemAccount;
import java.sql.Date;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores one version of one template, in one transaction. A lock on the template's name makes instances take turns, so
 * one file makes one version. Versions are only ever added at the end, so an instance with older files moves nothing
 * back.
 */
@Component
class TemplatePublisher {

    private final JdbcClient jdbc;
    private final RoadmapRepository roadmaps;
    private final VersionWriter writer;

    TemplatePublisher(JdbcClient jdbc, RoadmapRepository roadmaps, VersionWriter writer) {
        this.jdbc = jdbc;
        this.roadmaps = roadmaps;
        this.writer = writer;
    }

    /** The hash of the file a version was loaded from, empty if that version has not been loaded. */
    Optional<String> loadedHash(String template, int version) {
        return jdbc.sql("SELECT t.content_sha256 FROM catalog_entries e "
                + "JOIN roadmap_versions v ON v.roadmap_id = e.roadmap_id "
                + "JOIN template_versions t ON t.version_id = v.id "
                + "WHERE e.template_key = ? AND v.version_no = ?")
                .params(template, version)
                .query(String.class)
                .optional();
    }

    static void requireUnchanged(String loaded, String found) {
        if (!loaded.equals(found)) {
            throw new TemplateException("it was changed after it was loaded. A loaded version cannot change, so put "
                    + "it back and add the change as a new version");
        }
    }

    /**
     * Versions must be published in order.
     *
     * @return false if another instance had already loaded this version
     */
    @Transactional
    boolean publish(String template, int version, String hash, TemplateApproval approval,
            TemplateRules.Checked checked) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")
                .param("catalog:" + template)
                .query((row, n) -> n)
                .single();
        // Asked again now that nobody else can be loading this template.
        Optional<String> loaded = loadedHash(template, version);
        if (loaded.isPresent()) {
            requireUnchanged(loaded.get(), hash);
            return false;
        }
        Optional<UUID> existing = jdbc.sql("SELECT roadmap_id FROM catalog_entries WHERE template_key = ?")
                .param(template)
                .query(UUID.class)
                .optional();
        Roadmap roadmap = existing
                .map(id -> roadmaps.lockLive(id).orElseThrow(() -> new TemplateException("its roadmap was deleted")))
                .orElseGet(() -> roadmaps.saveAndFlush(
                        Roadmap.curated(SystemAccount.ID, checked.title(), checked.summary())));

        UUID versionId = writer.insert(roadmap.id(), roadmap.latestVersionId(), VersionAuthor.USER, null,
                checked.draft(), checked.nodeKeys());
        roadmap.rename(checked.title());
        roadmap.changeGoal(checked.summary());
        roadmap.advanceTo(versionId);
        roadmaps.flush();

        UUID entry = entry(template, checked.goal(), roadmap.id());
        jdbc.sql("DELETE FROM catalog_names WHERE entry_id = ?").param(entry).update();
        checked.names().forEach(name -> jdbc.sql(
                "INSERT INTO catalog_names (entry_id, name, name_key) VALUES (?, ?, ?)")
                .params(entry, name.name(), name.key())
                .update());
        jdbc.sql("INSERT INTO template_versions "
                + "(version_id, content_sha256, approved_by, approved_on, links_checked_on) VALUES (?, ?, ?, ?, ?)")
                .params(versionId, hash, approval.approvedBy(), Date.valueOf(approval.approvedOn()),
                        Date.valueOf(approval.linksCheckedOn()))
                .update();
        checked.placements().forEach(rule -> jdbc.sql(
                "INSERT INTO node_placement_rules (version_id, node_key, from_level, question) VALUES (?, ?, ?, ?)")
                .params(versionId, rule.nodeKey(), rule.from().name(), rule.question())
                .update());
        return true;
    }

    /** A retired entry stays retired: only the goal follows the new version. */
    private UUID entry(String template, String goal, UUID roadmapId) {
        return jdbc.sql("INSERT INTO catalog_entries (template_key, goal, roadmap_id) VALUES (?, ?, ?) "
                + "ON CONFLICT (template_key) DO UPDATE SET goal = excluded.goal, updated_at = now() RETURNING id")
                .params(template, goal, roadmapId)
                .query(UUID.class)
                .single();
    }
}
