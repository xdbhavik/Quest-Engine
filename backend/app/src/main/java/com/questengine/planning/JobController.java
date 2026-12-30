package com.questengine.planning;

import com.questengine.identity.OwnerCheck;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
class JobController {

    private final JobStore store;
    private final OwnerCheck ownerCheck;
    private final JobStreams streams;
    private final JobMessages messages;

    JobController(JobStore store, OwnerCheck ownerCheck, JobStreams streams, JobMessages messages) {
        this.store = store;
        this.streams = streams;
        this.messages = messages;
        this.ownerCheck = ownerCheck;
    }

    /** The caller's own job. Anyone else's gets the answer a missing one gets. */
    @GetMapping("/api/jobs/{id}")
    JobResponse get(@PathVariable UUID id) {
        return messages.describe(ownerCheck.require(store.find(id), Job::userId));
    }

    /** The same, as server-sent events that follow the job. */
    @GetMapping(path = "/api/jobs/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter events(@PathVariable UUID id, HttpServletResponse response) {
        Job job = ownerCheck.require(store.find(id), Job::userId);
        // Tells nginx to pass each event on as it comes.
        response.setHeader("X-Accel-Buffering", "no");
        return streams.open(job);
    }

    /** A reader that leaves is not a failure, and there is nobody left to answer. */
    @ExceptionHandler(IOException.class)
    void readerGone() {
    }
}
