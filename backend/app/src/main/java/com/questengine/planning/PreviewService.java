package com.questengine.planning;

import com.questengine.blueprint.PreviewRoadmaps;
import com.questengine.identity.Learners;
import com.questengine.identity.OwnerCheck;
import com.questengine.progress.QuestStarts;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** A user's previews (tasks 2.6.2 to 2.6.4). */
@Service
class PreviewService {

    private final JobStore store;
    private final OwnerCheck owners;
    private final PreviewStates states;
    private final PreviewRoadmaps roadmaps;
    private final QuestStarts quests;
    private final JobMessages messages;
    private final Learners learners;

    PreviewService(JobStore store, OwnerCheck owners, PreviewStates states, PreviewRoadmaps roadmaps,
            QuestStarts quests, JobMessages messages, Learners learners) {
        this.store = store;
        this.owners = owners;
        this.states = states;
        this.roadmaps = roadmaps;
        this.quests = quests;
        this.messages = messages;
        this.learners = learners;
    }

    /**
     * An open preview of the caller's own. Everything is read as it was at one moment, so a preview that is deleted
     * meanwhile is shown whole or not at all.
     *
     * @throws com.questengine.shared.error.ApiException a 404 unless the job is the caller's, or a 409
     *     {@code PREVIEW_UNAVAILABLE} with the state it is in
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    PreviewResponse read(UUID jobId) {
        Job job = owners.require(store.find(jobId), Job::userId);
        if (states.of(job) != PreviewState.OPEN) {
            throw states.unavailable(job);
        }
        PlanRequest request = GenerationInput.read(job.input()).orElseThrow();
        AskedSchedule asked = AskedSchedule.read(job.input());
        PreviewRoadmaps.Shown plan = roadmaps.read(job.resultVersionId()).orElseThrow();
        return new PreviewResponse(jobId, job.preview().origin(), job.preview().expiresAt(), plan.roadmapId(),
                plan.title(), request.level(), request.cost(), request.language(),
                new PreviewResponse.Schedule(asked.dailyMinutes(), asked.targetDate()),
                quests.fit(job.userId(), plan.version(), asked.dailyMinutes(), asked.targetDate()), plan.version(),
                false, job.healthNotice(), messages.disclaimer(job));
    }

    /** @param created false if an earlier call had accepted it already */
    record Acceptance(UUID enrollmentId, boolean created) {
    }

    /**
     * Turns the plan into a roadmap of the user's and starts it, all in one transaction, and once: whoever repeats the
     * request, also much later, gets the enrollment that the first one made. The schedule is the one sent now. The rest
     * is what the plan was made for. Locks are taken in the order job, user, roadmap, enrollment.
     *
     * @throws com.questengine.shared.error.ApiException a 404 unless the job is the caller's, a 409
     *     {@code PREVIEW_UNAVAILABLE} with the state it is in, or a 400 if the target date is past, which leaves the
     *     preview open
     */
    @Transactional
    Acceptance accept(UUID jobId, AcceptPreviewRequest schedule) {
        Job job = owners.require(store.lock(jobId), Job::userId);
        PreviewState state = states.of(job);
        if (state == PreviewState.ACCEPTED) {
            return new Acceptance(job.preview().enrollmentId(), false);
        }
        // Other kinds of job will change a roadmap that is there already, so this must never start one from them.
        if (job.kind() != JobKind.GENERATE || state != PreviewState.OPEN) {
            throw states.unavailable(job);
        }
        PlanRequest request = GenerationInput.read(job.input()).orElseThrow();
        learners.lock(job.userId());
        UUID roadmap = roadmaps.release(job.resultVersionId());
        UUID enrollment = quests.start(job.userId(), new QuestStarts.Accepted(roadmap, job.resultVersionId(),
                job.preview().origin() == PlanOrigin.CACHED, request.level(), request.cost() == PlanCost.FREE_ONLY,
                request.language(), schedule.dailyMinutes(), schedule.targetDate(), job.healthNotice()));
        store.accept(jobId, enrollment);
        return new Acceptance(enrollment, true);
    }
}
