package com.questengine.blueprint;

import java.util.List;

/** One page of the caller's roadmaps, without their graphs. */
record RoadmapListResponse(List<RoadmapSummary> roadmaps, int page, boolean hasMore) {
}
