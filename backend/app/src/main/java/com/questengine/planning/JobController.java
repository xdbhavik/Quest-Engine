package com.questengine.planning;

import com.questengine.identity.OwnerCheck;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class JobController {

    private final JobStore store;
    private final OwnerCheck ownerCheck;

    JobController(JobStore store, OwnerCheck ownerCheck) {
        this.store = store;
        this.ownerCheck = ownerCheck;
    }

    /** The caller's own job. Anyone else's gets the answer a missing one gets. */
    @GetMapping("/api/jobs/{id}")
    JobResponse get(@PathVariable UUID id) {
        return JobResponse.of(ownerCheck.require(store.find(id), Job::userId));
    }
}
