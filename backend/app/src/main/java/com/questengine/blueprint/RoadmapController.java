package com.questengine.blueprint;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/roadmaps")
class RoadmapController {

    private final RoadmapService roadmaps;

    RoadmapController(RoadmapService roadmaps) {
        this.roadmaps = roadmaps;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    RoadmapSummary create(@Valid @RequestBody CreateRoadmapRequest body) {
        return roadmaps.create(body);
    }

    @GetMapping("/{id}")
    RoadmapDetail get(@PathVariable UUID id) {
        return roadmaps.get(id);
    }

    @PatchMapping("/{id}")
    RoadmapSummary update(@PathVariable UUID id, @Valid @RequestBody UpdateRoadmapRequest body) {
        return roadmaps.update(id, body);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        roadmaps.delete(id);
    }
}
