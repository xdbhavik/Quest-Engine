package com.questengine.blueprint;

import com.questengine.identity.CurrentUser;
import com.questengine.identity.OwnerCheck;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Roadmap metadata. Only the owner may read or change a roadmap until sharing opens, whatever its visibility. The one
 * exception is reading a roadmap the catalog lists, which every signed-in user may do. Changes lock the row first, so
 * they take turns with a draft save.
 */
@Service
class RoadmapService {

    /** A PLACEHOLDER: neither plan gives a page size. */
    static final int PAGE_SIZE = 50;
    static final int MAX_PAGE = 100_000;

    // The ID settles ties, so that no roadmap is on two pages or on none.
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.asc("id"));

    private final RoadmapRepository roadmaps;
    private final RoadmapVersionRepository versions;
    private final VersionReader reader;
    private final CatalogRepository catalog;
    private final OwnerCheck owners;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    RoadmapService(RoadmapRepository roadmaps, RoadmapVersionRepository versions, VersionReader reader,
            CatalogRepository catalog, OwnerCheck owners, CurrentUser currentUser, Clock clock,
            ApplicationEventPublisher events) {
        this.roadmaps = roadmaps;
        this.versions = versions;
        this.reader = reader;
        this.catalog = catalog;
        this.owners = owners;
        this.currentUser = currentUser;
        this.clock = clock;
        this.events = events;
    }

    /** No version is made. The first valid draft becomes version 1. */
    @Transactional
    RoadmapSummary create(CreateRoadmapRequest request) {
        String goal = request.goalText() == null || request.goalText().isEmpty() ? null : request.goalText();
        return RoadmapSummary.of(
                roadmaps.saveAndFlush(new Roadmap(currentUser.id(), request.title(), goal)), null);
    }

    /** Only the caller's own, so curated roadmaps are not listed here. The catalog lists those. */
    @Transactional(readOnly = true)
    RoadmapListResponse list(int page) {
        Slice<Roadmap> found = roadmaps.findByOwnerIdAndDeletedAtIsNullAndPreviewFalse(
                currentUser.id(), PageRequest.of(page, PAGE_SIZE, NEWEST_FIRST));
        Map<UUID, Integer> versionNos = versions
                .findAllById(found.stream().map(Roadmap::latestVersionId).filter(Objects::nonNull).toList())
                .stream()
                .collect(Collectors.toMap(RoadmapVersion::id, RoadmapVersion::versionNo));
        return new RoadmapListResponse(found.stream()
                .map(roadmap -> RoadmapSummary.of(roadmap, roadmap.latestVersionId() == null ? null
                        : versionNos.get(roadmap.latestVersionId())))
                .toList(), page, found.hasNext());
    }

    @Transactional(readOnly = true)
    RoadmapDetail get(UUID id) {
        Optional<Roadmap> found = roadmaps.findLive(id);
        Roadmap roadmap = found.isPresent() && catalog.isListed(id)
                ? found.get()
                : owners.require(found, Roadmap::ownerId);
        VersionView latest = roadmap.latestVersionId() == null ? null : reader.read(roadmap.latestVersionId());
        List<PlacementQuestion> placement = latest == null ? List.of() : reader.placement(latest.id());
        return new RoadmapDetail(RoadmapSummary.of(roadmap, latest == null ? null : latest.versionNo()),
                roadmap.ownerId().equals(currentUser.id()), versions.firstOrigin(id).orElse(null), latest,
                placement);
    }

    @Transactional
    RoadmapSummary update(UUID id, UpdateRoadmapRequest changes) {
        Roadmap roadmap = owned(id);
        if (changes.title() != null) {
            roadmap.rename(changes.title());
        }
        if (changes.goalText() != null) {
            roadmap.changeGoal(changes.goalText().isEmpty() ? null : changes.goalText());
        }
        // Written now, so that the answer carries the new time of change.
        roadmaps.flush();
        Integer versionNo = roadmap.latestVersionId() == null ? null
                : versions.findById(roadmap.latestVersionId()).orElseThrow().versionNo();
        return RoadmapSummary.of(roadmap, versionNo);
    }

    /**
     * Hides the roadmap and keeps its versions, so that learners pinned to one can go on reading it (task 1.4.4).
     * Enrolling must therefore lock the roadmap and refuse a deleted one. Other modules clean up in this transaction.
     */
    @Transactional
    void delete(UUID id) {
        owned(id).delete(clock.instant());
        events.publishEvent(new RoadmapDeleted(id));
    }

    private Roadmap owned(UUID id) {
        return owners.require(roadmaps.lockLive(id), Roadmap::ownerId);
    }
}
