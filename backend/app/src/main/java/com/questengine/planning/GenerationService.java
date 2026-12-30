package com.questengine.planning;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.identity.Learners;
import com.questengine.progress.QuestStarts;
import com.questengine.shared.error.ApiException;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Answers a request for a plan: with one there is, or with a job that makes one (task 2.6.1). */
@Service
class GenerationService {

    private final Learners learners;
    private final QuestStarts quests;
    private final JobService jobs;
    private final ReadyPlans ready;
    private final SafetyReview safety;
    private final ModelChoices choices;
    private final CurrentVersions versions;
    private final ApplicationEventPublisher events;

    GenerationService(Learners learners, QuestStarts quests, JobService jobs, ReadyPlans ready, SafetyReview safety,
            ModelChoices choices, CurrentVersions versions, ApplicationEventPublisher events) {
        this.learners = learners;
        this.quests = quests;
        this.jobs = jobs;
        this.ready = ready;
        this.safety = safety;
        this.choices = choices;
        this.versions = versions;
        this.events = events;
    }

    /**
     * In one transaction, under the user's row, so that a request that is sent twice is answered the same way twice and
     * paid for once. The order matters: the repeat, the catalog, which also works while generation is off, the shared
     * cache, and only then a job. Count the request against the rate limit before calling this.
     *
     * @throws ApiException a 409 if the request key was used for something else, a 400 for a date or model that cannot
     *     be, a 503 {@code GENERATION_UNAVAILABLE} while no plan can be served or made, and what
     *     {@link JobService#submit} throws. Each leaves nothing behind
     */
    @Transactional
    GenerateResponse ask(UUID userId, GenerateRequest request) {
        long asked = System.nanoTime();
        Learners.Learner learner = learners.lock(userId);
        ObjectNode input = request.input();
        Optional<Job> earlier = jobs.earlier(userId, JobKind.GENERATE, input, request.requestKey(),
                request.keySource(), request.model());
        if (earlier.isPresent()) {
            return new GenerateResponse(earlier.get().id(), null);
        }
        quests.requireUsableTarget(request.targetDate(), learner.today());
        return switch (ready.find(userId, request.plan(), request.templateDeclined(), request.newPlan(),
                () -> current(request))) {
            case ReadyPlan.Template template -> {
                events.publishEvent(new PlanReady(PlanOrigin.CURATED, Duration.ofNanos(System.nanoTime() - asked)));
                yield new GenerateResponse(null, template.roadmapId());
            }
            case ReadyPlan.Copy copy -> new GenerateResponse(
                    jobs.cached(userId, input, request.requestKey(), request.keySource(), copy).id(), null);
            case ReadyPlan.None none -> new GenerateResponse(jobs.submit(userId, JobKind.GENERATE, input,
                    request.requestKey(), request.keySource(), request.model()).job().id(), null);
        };
    }

    /** Without a policy in force not even a plan that was made before may be served (record 0051). */
    private PlanVersions current(GenerateRequest request) {
        if (!safety.inForce()) {
            throw unavailable();
        }
        return versions.of(choices.require(request.keySource(), request.model()))
                .orElseThrow(GenerationService::unavailable);
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "GENERATION_UNAVAILABLE",
                "New plans cannot be generated right now. Try again later.", Map.of());
    }
}
