package com.questengine.progress;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class EnrollmentController {

    private final EnrollmentService enrollments;

    EnrollmentController(EnrollmentService enrollments) {
        this.enrollments = enrollments;
    }

    /** The caller's own, in any status. Pages count from 0. */
    @GetMapping("/api/enrollments")
    EnrollmentListResponse list(
            @RequestParam(defaultValue = "0") @Min(0) @Max(EnrollmentService.MAX_PAGE) int page) {
        return enrollments.list(page);
    }

    @GetMapping("/api/enrollments/{id}")
    EnrollmentDetail get(@PathVariable UUID id) {
        return enrollments.get(id);
    }

    @PatchMapping("/api/enrollments/{id}")
    Enrollment update(@PathVariable UUID id, @Valid @RequestBody UpdateEnrollmentRequest body) {
        return enrollments.update(id, body);
    }

    /** "Start This Quest". */
    @PostMapping("/api/roadmaps/{id}/enroll")
    @ResponseStatus(HttpStatus.CREATED)
    Enrollment enroll(@PathVariable UUID id, @Valid @RequestBody EnrollRequest body) {
        return enrollments.enroll(id, body);
    }
}
