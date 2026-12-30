package com.questengine.planning;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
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

    /** 201 if this started the quest, and 200 with the same quest if it had been started before. */
    @PostMapping("/accept")
    ResponseEntity<AcceptPreviewResponse> accept(@PathVariable UUID id, @Valid @RequestBody AcceptPreviewRequest body) {
        PreviewService.Acceptance accepted = previews.accept(id, body);
        return ResponseEntity.status(accepted.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(new AcceptPreviewResponse(accepted.enrollmentId()));
    }

    @PostMapping("/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reject(@PathVariable UUID id) {
        previews.reject(id);
    }
}
