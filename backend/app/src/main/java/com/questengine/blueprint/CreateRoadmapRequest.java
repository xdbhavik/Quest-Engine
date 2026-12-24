package com.questengine.blueprint;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Text is cleaned as it is read, so the rules apply to what will be stored. Visibility cannot be chosen yet. */
record CreateRoadmapRequest(
        @NotBlank @Size(max = MAX_TITLE) String title,
        @Size(max = MAX_GOAL) String goalText) {

    static final int MAX_TITLE = 120;
    static final int MAX_GOAL = 2000;

    CreateRoadmapRequest {
        title = PlainText.line(title, MAX_TITLE);
        goalText = PlainText.block(goalText, MAX_GOAL);
    }
}
