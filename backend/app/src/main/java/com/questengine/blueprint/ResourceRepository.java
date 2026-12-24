package com.questengine.blueprint;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface ResourceRepository extends JpaRepository<Resource, UUID> {

    @Query("select r from Resource r where r.nodeId in (select n.id from Node n where n.versionId = :versionId) "
            + "order by r.sortOrder")
    List<Resource> ofVersion(UUID versionId);
}
