package com.questengine.blueprint;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.List;

/**
 * The summary fields, whether the caller may change the roadmap, and the newest version, which is null before the first
 * save. The placement questions are those of that version, empty for a roadmap that has none. The origin says where the
 * roadmap was first copied from, null if nowhere. It stays when the copy is edited, and such a roadmap can be reported.
 */
record RoadmapDetail(@JsonUnwrapped RoadmapSummary summary, boolean editable, VersionOrigin origin, VersionView latestVersion,
        List<PlacementQuestion> placement) {
}
