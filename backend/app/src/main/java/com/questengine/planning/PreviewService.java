package com.questengine.planning;

import com.questengine.blueprint.PreviewRoadmaps;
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

    PreviewService(JobStore store, OwnerCheck owners, PreviewStates states, PreviewRoadmaps roadmaps,
            QuestStarts quests, JobMessages messages) {
        this.store = store;
        this.owners = owners;
        this.states = states;
        this.roadmaps = roadmaps;
        this.quests = quests;
        this.messages = messages;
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
}
