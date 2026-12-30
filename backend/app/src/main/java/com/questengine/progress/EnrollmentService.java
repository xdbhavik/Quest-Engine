package com.questengine.progress;

import com.questengine.blueprint.RoadmapVersions;
import com.questengine.blueprint.VersionView;
import com.questengine.graph.CriticalPath;
import com.questengine.identity.CurrentUser;
import com.questengine.identity.Learners;
import com.questengine.identity.OwnerCheck;
import com.questengine.shared.error.ApiException;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A learner's enrollments. Locks are taken in one order, the same everywhere: user row, roadmap, enrollment. No XP or
 * qualifying activity comes of anything here.
 */
@Service
class EnrollmentService {

    /** A PLACEHOLDER: neither plan limits how far off a target date may be. */
    static final int MAX_TARGET_YEARS = 10;

    /** A PLACEHOLDER: neither plan gives a page size. */
    static final int PAGE_SIZE = 50;
    static final int MAX_PAGE = 100_000;

    private final EnrollmentRepository enrollments;
    private final RoadmapVersions versions;
    private final Learners learners;
    private final CurrentUser currentUser;
    private final OwnerCheck owners;
    private final ProgressRepository progress;

    EnrollmentService(EnrollmentRepository enrollments, ProgressRepository progress, RoadmapVersions versions,
            Learners learners, CurrentUser currentUser, OwnerCheck owners) {
        this.enrollments = enrollments;
        this.progress = progress;
        this.versions = versions;
        this.learners = learners;
        this.currentUser = currentUser;
        this.owners = owners;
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
        return start(userId, learner, roadmapId, source(roadmap), request, null);
    }

    /**
     * Starts a plan that its owner has just accepted. The caller has shown that it is theirs, and holds the user row and
     * then the roadmap. Such a plan has no placement questions, so nothing is credited.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Enrollment startAccepted(UUID userId, UUID roadmapId, PlanSource source, EnrollRequest request,
            String healthNotice) {
        return start(userId, learners.lock(userId), roadmapId, source, request, healthNotice);
    }

    /** The one way in which a run begins. The user row and the roadmap are held, and the version is the roadmap's. */
    private Enrollment start(UUID userId, Learners.Learner learner, UUID roadmapId, PlanSource source,
            EnrollRequest request, String healthNotice) {
        requireUsableTarget(request.targetDate(), learner.today());

        UUID versionId = request.versionId();
        VersionView version = versions.read(versionId);
        Set<UUID> confirmed = new LinkedHashSet<>(request.confirmedNodeKeys());
        Set<UUID> refused = Placement.refused(version, versions.placement(versionId), request.startingLevel(),
                confirmed);
        if (!refused.isEmpty()) {
            throw invalid("confirmedNodeKeys",
                    "These cannot be credited at your level, or need a prerequisite confirmed too: " + refused.size());
        }

        Enrollment enrollment = enrollments.insert(userId, roadmapId, source, request,
                request.dailyMinutes() == null ? learner.dailyBudgetMinutes() : request.dailyMinutes(), healthNotice);
        enrollments.insertCredits(enrollment.id(), confirmed);
        enrollments.insertProgress(enrollment.id(), Placement.start(version, confirmed));
        return enrollment;
    }

    /**
     * Changes the schedule or abandons an active enrollment. Nothing else is stored: the pace is worked out when the
     * enrollment is read, by the same rules as before. The progress revision rises only if something really changes.
     */
    @Transactional
    Enrollment update(UUID id, UpdateEnrollmentRequest changes) {
        Learners.Learner learner = learners.lock(currentUser.id());
        Enrollment enrollment = owners.require(enrollments.lock(id), EnrollmentRepository.Owned::userId)
                .enrollment();
        if (enrollment.status() != EnrollmentStatus.ACTIVE) {
            throw ApiException.conflict("Only an active enrollment can be changed.",
                    Map.of("status", enrollment.status()));
        }
        if (changes.status() != null && changes.status() != EnrollmentStatus.ABANDONED) {
            throw invalid("status", "can only be ABANDONED");
        }
        boolean clear = Boolean.TRUE.equals(changes.clearTargetDate());
        if (clear && changes.targetDate() != null) {
            throw invalid("clearTargetDate", "cannot be true with a targetDate");
        }
        LocalDate target = enrollment.targetDate();
        if (clear) {
            target = null;
        } else if (changes.targetDate() != null && !changes.targetDate().equals(target)) {
            requireUsableTarget(changes.targetDate(), learner.today());
            target = changes.targetDate();
        }
        int daily = changes.dailyMinutes() == null ? enrollment.dailyMinutes() : changes.dailyMinutes();
        EnrollmentStatus status = changes.status() == null ? enrollment.status() : changes.status();
        if (daily == enrollment.dailyMinutes() && Objects.equals(target, enrollment.targetDate())
                && status == enrollment.status()) {
            return enrollment;
        }
        return enrollments.change(id, daily, target, status);
    }

    @Transactional(readOnly = true)
    EnrollmentListResponse list(int page) {
        // One more than a page, to see whether there is another.
        List<Enrollment> found = enrollments.ofUser(currentUser.id(), PAGE_SIZE + 1, (long) page * PAGE_SIZE);
        List<Enrollment> shown = found.subList(0, Math.min(found.size(), PAGE_SIZE));
        Map<UUID, String> titles = versions.titles(shown.stream().map(Enrollment::roadmapId).toList());
        return new EnrollmentListResponse(shown.stream()
                .map(enrollment -> new EnrollmentListResponse.Item(enrollment, titles.get(enrollment.roadmapId())))
                .toList(), page, found.size() > PAGE_SIZE);
    }

    /**
     * Reads the pinned version through the enrollment, so it stays readable after the roadmap is deleted or retired. The
     * pace and the resources are worked out now, from the enrollment's and the account's present values.
     */
    @Transactional(readOnly = true)
    EnrollmentDetail get(UUID id) {
        Enrollment enrollment = owners.require(enrollments.find(id), EnrollmentRepository.Owned::userId)
                .enrollment();
        Learners.Learner learner = learners.find(currentUser.id());
        VersionView version = versions.read(enrollment.versionId());
        Map<UUID, Transitions.Progress> states = progress.nodes(id);
        Set<UUID> ticked = progress.doneItems(id);
        Set<UUID> credited = enrollments.credits(id);
        Set<UUID> done = new HashSet<>(credited);
        states.forEach((key, node) -> {
            if (node.state() == NodeState.COMPLETED) {
                done.add(key);
            }
        });
        Pacing.Pace pace = Pacing.of(version, done, ticked, learner.today(), enrollment.targetDate(),
                enrollment.dailyMinutes(), learner.dailyBudgetMinutes());
        List<EnrollmentDetail.Node> nodes = version.nodes().stream()
                .map(node -> view(node, credited.contains(node.key()) ? null : states.get(node.key()), ticked,
                        enrollment))
                .toList();
        return new EnrollmentDetail(enrollment,
                versions.titles(List.of(enrollment.roadmapId())).get(enrollment.roadmapId()), version.versionNo(),
                pace, nodes, version.edges(), criticalPath(version, done, ticked));
    }

    private static PlanSource source(RoadmapVersions.Enrollable roadmap) {
        if (roadmap.curated()) {
            return PlanSource.CURATED;
        }
        if (roadmap.cached()) {
            return PlanSource.CACHED;
        }
        return roadmap.generated() ? PlanSource.GENERATED : PlanSource.MANUAL;
    }

    private static List<UUID> criticalPath(VersionView version, Set<UUID> done, Set<UUID> ticked) {
        Map<String, VersionView.NodeView> nodes = version.nodes().stream()
                .collect(Collectors.toMap(node -> node.key().toString(), Function.identity()));
        CriticalPath path = CriticalPath.of(Placement.graph(version), node -> {
            VersionView.NodeView view = nodes.get(node.key());
            return done.contains(view.key()) ? 0 : WorkMinutes.remaining(view, ticked);
        });
        // A finished node takes no minutes, so the chain may pass through it. It is not work to point out.
        return path.nodeKeys().stream()
                .map(UUID::fromString)
                .filter(key -> !done.contains(key))
                .toList();
    }

    /** @param progress null for a credited node */
    private static EnrollmentDetail.Node view(VersionView.NodeView node, Transitions.Progress progress,
            Set<UUID> ticked, Enrollment enrollment) {
        ResourceSelection.Choice choice = ResourceSelection.select(node.resources(), enrollment.freeOnly(),
                enrollment.language(), enrollment.startingLevel());
        return new EnrollmentDetail.Node(node.key(), node.title(), node.description(), node.tier(),
                node.estimatedMinutes(), node.requiredGoal(), node.position(), node.xpValue(),
                progress == null ? "CREDITED" : progress.state().name(),
                progress != null && progress.prerequisiteReopened(),
                node.checklist().stream()
                        .map(item -> new EnrollmentDetail.Item(item.key(), item.label(), item.estimatedMinutes(),
                                ticked.contains(item.key())))
                        .toList(),
                choice.fit(), choice.resources());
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
