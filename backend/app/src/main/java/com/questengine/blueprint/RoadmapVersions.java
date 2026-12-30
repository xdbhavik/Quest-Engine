package com.questengine.blueprint;

import com.questengine.identity.OwnerCheck;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Versions as other modules may see them. */
@Component
public class RoadmapVersions {

    /**
     * @param latestVersionId null if nothing has been saved
     * @param curated         whether the catalog lists the roadmap
     * @param cached          whether that version is an unchanged copy from the shared plan cache
     * @param generated       whether a model wrote that version for this owner, and nobody has edited it since
     */
    public record Enrollable(UUID latestVersionId, boolean curated, boolean cached, boolean generated) {
    }

    private final RoadmapRepository roadmaps;
    private final RoadmapVersionRepository versions;
    private final CatalogRepository catalog;
    private final VersionReader reader;
    private final OwnerCheck owners;

    RoadmapVersions(RoadmapRepository roadmaps, RoadmapVersionRepository versions, CatalogRepository catalog,
            VersionReader reader, OwnerCheck owners) {
        this.roadmaps = roadmaps;
        this.versions = versions;
        this.catalog = catalog;
        this.reader = reader;
        this.owners = owners;
    }

    /**
     * Holds a shared lock on the roadmap until the caller's transaction ends, so that it is not deleted or given a new
     * version meanwhile. Lock the user row before this, and an enrollment after it.
     *
     * @throws com.questengine.shared.error.ApiException a 404 unless the roadmap is the caller's own or in the catalog
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Enrollable lockForEnrollment(UUID roadmapId) {
        Optional<Roadmap> found = roadmaps.shareLive(roadmapId);
        boolean curated = found.isPresent() && catalog.isListed(roadmapId);
        Roadmap roadmap = curated ? found.get() : owners.require(found, Roadmap::ownerId);
        UUID latest = roadmap.latestVersionId();
        RoadmapVersion version = latest == null ? null : versions.findById(latest).orElseThrow();
        boolean cached = version != null && version.origin() == VersionOrigin.CACHE;
        return new Enrollable(latest, curated, cached,
                version != null && !cached && version.createdBy() == VersionAuthor.AI);
    }

    /**
     * Keeps the caller's own roadmap from being changed or deleted until their transaction ends, also one that is still
     * a preview. Lock the user row before this.
     *
     * @throws com.questengine.shared.error.ApiException a 404 unless the roadmap is the caller's own
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockOwned(UUID roadmapId) {
        owners.require(roadmaps.shareLiveOrPreview(roadmapId), Roadmap::ownerId);
    }

    /** The titles of roadmaps, deleted ones too. No permission check: the caller must already have one. */
    public Map<UUID, String> titles(Collection<UUID> roadmapIds) {
        return roadmaps.findAllById(roadmapIds).stream()
                .collect(Collectors.toMap(Roadmap::id, Roadmap::title));
    }

    /** No permission check: the caller must already have one. A deleted roadmap's versions can still be read. */
    public VersionView read(UUID versionId) {
        return reader.read(versionId);
    }

    /** The placement questions of a version, which only curated ones have. No permission check, as above. */
    public List<PlacementQuestion> placement(UUID versionId) {
        return reader.placement(versionId);
    }
}
