package com.questengine.progress;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class EnrollmentController {

    private final EnrollmentService enrollments;

    EnrollmentController(EnrollmentService enrollments) {
        this.enrollments = enrollments;
    }

    /** "Start This Quest". */
    @PostMapping("/api/roadmaps/{id}/enroll")
    @ResponseStatus(HttpStatus.CREATED)
    Enrollment enroll(@PathVariable UUID id, @Valid @RequestBody EnrollRequest body) {
        return enrollments.enroll(id, body);
    }
}
