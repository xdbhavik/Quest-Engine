package com.questengine.planning;

import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The plan that a job made, until its owner has decided. Someone else's job looks like a missing one. */
@RestController
@RequestMapping("/api/jobs/{id}")
class PreviewController {

    private final PreviewService previews;

    PreviewController(PreviewService previews) {
        this.previews = previews;
    }

    /** On its own, so that a plan is sent only when it is asked for and never through the job's event stream. */
    @GetMapping("/preview")
    PreviewResponse read(@PathVariable UUID id) {
        return previews.read(id);
    }
}
