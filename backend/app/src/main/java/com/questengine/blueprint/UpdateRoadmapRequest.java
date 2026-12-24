package com.questengine.blueprint;

import jakarta.validation.constraints.Size;

/** A field left out or null stays as it is. A blank goal removes the goal. */
record UpdateRoadmapRequest(
        @Size(min = 1, max = CreateRoadmapRequest.MAX_TITLE) String title,
        @Size(max = CreateRoadmapRequest.MAX_GOAL) String goalText) {

    UpdateRoadmapRequest {
        title = PlainText.line(title, CreateRoadmapRequest.MAX_TITLE);
        goalText = PlainText.block(goalText, CreateRoadmapRequest.MAX_GOAL);
    }
}
