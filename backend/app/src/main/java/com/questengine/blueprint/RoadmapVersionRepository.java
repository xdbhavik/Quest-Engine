package com.questengine.blueprint;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface RoadmapVersionRepository extends JpaRepository<RoadmapVersion, UUID> {
}
