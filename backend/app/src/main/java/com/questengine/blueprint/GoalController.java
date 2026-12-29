package com.questengine.blueprint;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The first step for a goal: is there a ready-made roadmap for it (project plan, section 7, step 1)? */
@RestController
@RequestMapping("/api/goals")
class GoalController {

    private final CatalogService catalog;

    GoalController(CatalogService catalog) {
        this.catalog = catalog;
    }

    /** Stores nothing, so a user who does not want the match just goes on. A POST keeps the goal out of access logs. */
    @PostMapping("/match")
    GoalMatchResponse match(@Valid @RequestBody GoalMatchRequest body) {
        return new GoalMatchResponse(catalog.match(body.goal()).orElse(null));
    }
}
