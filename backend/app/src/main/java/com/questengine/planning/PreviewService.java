package com.questengine.planning;

import com.questengine.blueprint.PreviewRoadmaps;
import com.questengine.identity.Learners;
import com.questengine.identity.OwnerCheck;
import com.questengine.progress.QuestStarts;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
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
    private final ApplicationEventPublisher events;

    PreviewService(JobStore store, OwnerCheck owners, PreviewStates states, PreviewRoadmaps roadmaps,
            QuestStarts quests, JobMessages messages, Learners learners, ApplicationEventPublisher events) {
        this.store = store;
        this.owners = owners;
        this.states = states;
        this.roadmaps = roadmaps;
        this.quests = quests;
        this.messages = messages;
        this.learners = learners;
        this.events = events;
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
        events.publishEvent(new PreviewDecided(job.preview().origin(), PreviewState.ACCEPTED));
        return new Acceptance(enrollment, true);
    }

    /**
     * Deletes the plan. The job stays, and so does what it cost: no allowance is given back, as the money is spent
     * (record 0047). A plan that others were given from the shared cache stays there. Repeating it changes nothing.
     *
     * @throws com.questengine.shared.error.ApiException a 404 unless the job is the caller's, or a 409
     *     {@code PREVIEW_UNAVAILABLE} if the plan was accepted or the job made none
     */
    @Transactional
    void reject(UUID jobId) {
        Job job = owners.require(store.lock(jobId), Job::userId);
        PreviewState state = states.of(job);
        if (job.kind() != JobKind.GENERATE || state == null || state == PreviewState.ACCEPTED) {
            throw states.unavailable(job);
        }
        if (job.preview().state() == PreviewState.OPEN) {
            // One whose time was up is recorded as that, though the user has now said no as well.
            drop(job, state == PreviewState.EXPIRED ? PreviewState.EXPIRED : PreviewState.REJECTED);
        }
    }

    /** Deletes the plan if its time is up. False if there was nothing to do, or if its owner is just deciding. */
    @Transactional
    boolean expire(UUID jobId) {
        Optional<Job> overdue = store.lockOverdue(jobId);
        overdue.ifPresent(job -> drop(job, PreviewState.EXPIRED));
        return overdue.isPresent();
    }

    private void drop(Job job, PreviewState why) {
        store.drop(job.id(), why);
        roadmaps.delete(job.resultVersionId());
        events.publishEvent(new PreviewDecided(job.preview().origin(), why));
    }
}
