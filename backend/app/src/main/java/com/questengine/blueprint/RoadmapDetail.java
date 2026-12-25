package com.questengine.blueprint;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * The summary fields, whether the caller may change the roadmap, and the newest version, which is null before the first
 * save.
 */
record RoadmapDetail(@JsonUnwrapped RoadmapSummary summary, boolean editable, VersionView latestVersion) {
}
