package com.questengine.blueprint;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** @param goal as the user wrote it, so it may be as long as a roadmap's goal text */
record GoalMatchRequest(@NotBlank @Size(max = CreateRoadmapRequest.MAX_GOAL) String goal) {

    GoalMatchRequest {
        goal = PlainText.block(goal, CreateRoadmapRequest.MAX_GOAL);
    }
}
