package com.questengine.blueprint;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface EdgeRepository extends JpaRepository<Edge, UUID> {

    @Query("select e from Edge e where e.versionId = :versionId order by e.fromNodeKey, e.toNodeKey")
    List<Edge> ofVersion(UUID versionId);
}
