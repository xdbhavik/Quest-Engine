package com.questengine.progress;

import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Actions on the nodes of an enrollment. */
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
}
