package com.questengine.blueprint;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface NodeRepository extends JpaRepository<Node, UUID> {

    @Query("select n from Node n where n.versionId = :versionId order by n.nodeKey")
    List<Node> ofVersion(UUID versionId);
}
