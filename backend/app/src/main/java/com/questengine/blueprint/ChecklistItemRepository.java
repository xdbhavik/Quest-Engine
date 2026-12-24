package com.questengine.blueprint;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface ChecklistItemRepository extends JpaRepository<ChecklistItem, UUID> {

    @Query("select c from ChecklistItem c where c.nodeId in (select n.id from Node n where n.versionId = :versionId) "
            + "order by c.sortOrder")
    List<ChecklistItem> ofVersion(UUID versionId);
}
