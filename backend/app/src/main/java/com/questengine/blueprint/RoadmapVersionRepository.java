package com.questengine.blueprint;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface RoadmapVersionRepository extends JpaRepository<RoadmapVersion, UUID> {

    /** Where a roadmap was copied from: the origin of its first version. Empty if it was made here. */
    @Query("select v.origin from RoadmapVersion v where v.roadmapId = :roadmapId and v.versionNo = 1")
    Optional<VersionOrigin> firstOrigin(UUID roadmapId);
}
