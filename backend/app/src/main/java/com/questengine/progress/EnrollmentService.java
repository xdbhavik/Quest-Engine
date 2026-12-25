package com.questengine.progress;

import com.questengine.blueprint.RoadmapVersions;
import com.questengine.blueprint.VersionView;
import com.questengine.identity.CurrentUser;
import com.questengine.identity.Learners;
import com.questengine.shared.error.ApiException;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A learner's enrollments. Locks are taken in one order, the same everywhere: user row, roadmap, enrollment. No XP or
 * qualifying activity comes of anything here.
 */
@Service
class EnrollmentService {

    /** A PLACEHOLDER: neither plan limits how far off a target date may be. */
    static final int MAX_TARGET_YEARS = 10;

    private final EnrollmentRepository enrollments;
    private final RoadmapVersions versions;
    private final Learners learners;
    private final CurrentUser currentUser;

    EnrollmentService(EnrollmentRepository enrollments, RoadmapVersions versions, Learners learners,
            CurrentUser currentUser) {
        this.enrollments = enrollments;
        this.versions = versions;
        this.learners = learners;
        this.currentUser = currentUser;
    }

    /**
     * Pins the version without copying it, applies the placement credits and then sets every other node's first state.
     * Nothing is written unless all of it is.
     */
    @Transactional
    Enrollment enroll(UUID roadmapId, EnrollRequest request) {
        UUID userId = currentUser.id();
        Learners.Learner learner = learners.lock(userId);
        RoadmapVersions.Enrollable roadmap = versions.lockForEnrollment(roadmapId);
        UUID latest = roadmap.latestVersionId();
        if (latest == null) {
            throw ApiException.conflict("The roadmap has no saved version yet.", Map.of());
        }
        if (!Objects.equals(latest, request.versionId())) {
            throw ApiException.conflict("The roadmap has changed since you opened it.",
                    Map.of("latestVersionId", latest));
        }
        enrollments.live(userId, roadmapId).ifPresent(existing -> {
            throw ApiException.conflict("You are already enrolled in this roadmap.",
                    Map.of("enrollmentId", existing));
        });
        requireUsableTarget(request.targetDate(), learner.today());

        VersionView version = versions.read(latest);
        Set<UUID> confirmed = new LinkedHashSet<>(request.confirmedNodeKeys());
        Set<UUID> refused = Placement.refused(version, versions.placement(latest), request.startingLevel(), confirmed);
        if (!refused.isEmpty()) {
            throw invalid("confirmedNodeKeys",
                    "These cannot be credited at your level, or need a prerequisite confirmed too: " + refused.size());
        }

        Enrollment enrollment = enrollments.insert(userId, roadmapId,
                roadmap.curated() ? PlanSource.CURATED : PlanSource.MANUAL, request,
                request.dailyMinutes() == null ? learner.dailyBudgetMinutes() : request.dailyMinutes());
        enrollments.insertCredits(enrollment.id(), confirmed);
        enrollments.insertProgress(enrollment.id(), Placement.start(version, confirmed));
        return enrollment;
    }

    private static void requireUsableTarget(LocalDate target, LocalDate today) {
        if (target != null && (target.isBefore(today) || target.isAfter(today.plusYears(MAX_TARGET_YEARS)))) {
            throw invalid("targetDate", "must be from today to " + MAX_TARGET_YEARS + " years ahead");
        }
    }

    /** The same shape as a failed field rule. */
    private static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Some fields are not valid.",
                Map.of("fields", List.of(Map.of("field", field, "message", message))));
    }
}
