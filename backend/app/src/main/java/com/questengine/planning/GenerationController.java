package com.questengine.planning;

import com.questengine.identity.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GenerationController {

    private final GenerationService generation;
    private final GenerationRateLimit limit;
    private final CurrentUser currentUser;

    GenerationController(GenerationService generation, GenerationRateLimit limit, CurrentUser currentUser) {
        this.generation = generation;
        this.limit = limit;
        this.currentUser = currentUser;
    }

    /** 202 with a job to follow, or 200 with the catalog's roadmap, for which there is nothing to wait. */
    @PostMapping("/api/roadmaps/generate")
    ResponseEntity<GenerateResponse> generate(@Valid @RequestBody GenerateRequest body, HttpServletRequest request) {
        UUID user = currentUser.id();
        limit.check(request.getRemoteAddr(), user);
        GenerateResponse answer = generation.ask(user, body);
        return ResponseEntity.status(answer.jobId() == null ? HttpStatus.OK : HttpStatus.ACCEPTED).body(answer);
    }
}
