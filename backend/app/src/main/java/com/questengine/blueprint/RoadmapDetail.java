package com.questengine.blueprint;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** The summary fields together with the newest version, which is null before the first save. */
record RoadmapDetail(@JsonUnwrapped RoadmapSummary summary, VersionView latestVersion) {
}
