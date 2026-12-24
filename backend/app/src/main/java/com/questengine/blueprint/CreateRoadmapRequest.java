package com.questengine.blueprint;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Text is cleaned as it is read, so the rules apply to what will be stored. Visibility cannot be chosen yet. */
record CreateRoadmapRequest(
        @NotBlank @Size(max = 120) String title,
        @Size(max = 2000) String goalText) {

    CreateRoadmapRequest {
        title = PlainText.line(title);
        goalText = PlainText.block(goalText);
    }
}
