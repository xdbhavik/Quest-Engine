package com.questengine.progress;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Actions on the nodes of an enrollment and on their checklists. */
@RestController
class ProgressController {

    private final ProgressService progress;

    ProgressController(ProgressService progress) {
        this.progress = progress;
    }

    @PostMapping("/api/enrollments/{id}/nodes/{nodeKey}/start")
    ProgressChange start(@PathVariable UUID id, @PathVariable UUID nodeKey) {
        return progress.start(id, nodeKey);
    }

    @PostMapping("/api/enrollments/{id}/nodes/{nodeKey}/complete")
    ProgressChange complete(@PathVariable UUID id, @PathVariable UUID nodeKey) {
        return progress.complete(id, nodeKey);
    }

    @PostMapping("/api/enrollments/{id}/nodes/{nodeKey}/abandon")
    ProgressChange abandon(@PathVariable UUID id, @PathVariable UUID nodeKey) {
        return progress.abandon(id, nodeKey);
    }

    @PostMapping("/api/enrollments/{id}/nodes/{nodeKey}/reopen")
    ProgressChange reopen(@PathVariable UUID id, @PathVariable UUID nodeKey) {
        return progress.reopen(id, nodeKey);
    }

    /** {@code itemId} is the item's stable key (decision C11). */
    @PutMapping("/api/enrollments/{id}/checklist/{itemId}")
    ChecklistChange check(@PathVariable UUID id, @PathVariable UUID itemId,
            @Valid @RequestBody ChecklistRequest body) {
        return progress.check(id, itemId, body.done());
    }
}
