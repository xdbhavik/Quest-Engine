package com.questengine.blueprint;

import jakarta.validation.constraints.Size;

/** A field left out or null stays as it is. A blank goal removes the goal. */
record UpdateRoadmapRequest(
        @Size(min = 1, max = 120) String title,
        @Size(max = 2000) String goalText) {

    UpdateRoadmapRequest {
        title = PlainText.line(title);
        goalText = PlainText.block(goalText);
    }
}
