package com.questengine.blueprint;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.List;

/**
 * The summary fields, whether the caller may change the roadmap, and the newest version, which is null before the first
 * save. The placement questions are those of that version, empty for a roadmap that has none.
 */
record RoadmapDetail(@JsonUnwrapped RoadmapSummary summary, boolean editable, VersionView latestVersion,
        List<PlacementQuestion> placement) {
}
