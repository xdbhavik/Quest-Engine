package com.questengine.planning;

import com.questengine.blueprint.GeneratedPlans;
import com.questengine.identity.Learners;
import com.questengine.planning.GeneratorPrompt.Prompt;
import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelCalls.CallFailedException;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Generates a plan (project plan, section 7, steps 2 to 5). One run is one attempt: it has the request reviewed, asks the
 * model for a draft once at most, checks the draft, and leaves saving it to the step that ends the job.
 *
 * <p>It is switched off, so that jobs stay in the queue, unless there are an approved safety policy and a real model
 * that our key or a user's own can pay for. Nothing runs without the policy, whatever the settings say.
 */
@Component
class GenerateHandler implements JobHandler {

    private final ModelChoices choices;
    private final ModelCalls calls;
    private final GeneratorPrompt prompts;
    private final PlanChecks checks;
    private final SafetyReview safety;
    private final CurrentVersions versions;
    private final GeneratedPlans plans;
    private final Learners learners;
    private final ApplicationEventPublisher events;
    private final JobStore store;

    GenerateHandler(ModelChoices choices, ModelCalls calls, GeneratorPrompt prompts, PlanChecks checks,
            SafetyReview safety, CurrentVersions versions, GeneratedPlans plans, Learners learners,
            ApplicationEventPublisher events, JobStore store) {
        this.choices = choices;
        this.calls = calls;
        this.prompts = prompts;
        this.checks = checks;
        this.safety = safety;
        this.versions = versions;
        this.plans = plans;
        this.learners = learners;
        this.events = events;
        this.store = store;
    }

    @Override
    public JobKind kind() {
        return JobKind.GENERATE;
    }

    @Override
    public boolean enabled() {
        return safety.inForce() && (choices.ours().isPresent() || !choices.own().isEmpty());
    }

    @Override
    public JobOutcome handle(Job job) throws InterruptedException {
        try (ModelCalls.Attempt attempt = calls.begin(job)) {
            return run(job, attempt);
        } catch (CallFailedException ex) {
            return ex.outcome();
        }
    }

    private JobOutcome run(Job job, ModelCalls.Attempt attempt) throws CallFailedException, InterruptedException {
        PlanRequest request = GenerationInput.read(job.input()).orElse(null);
        if (request == null) {
            return new JobOutcome.Failed("INVALID_INPUT", null);
        }
        SafetyReview.Case review = safety.open(request, attempt, new Note(job));
        SafetyPolicy.Health health;
        switch (review.request()) {
            case SafetyReview.Refused refused -> {
                return new JobOutcome.Failed("REQUEST_NOT_ALLOWED", PlanChecks.details(refused));
            }
            case SafetyReview.Allowed allowed -> health = allowed.health();
        }
        Prompt prompt = prompts.of(request, health, job.retryErrors(), attempt.room(ModelStep.DRAFT)).orElse(null);
        if (prompt == null) {
            return new JobOutcome.Failed("INPUT_TOO_LARGE", null);
        }
        Answered draft = attempt.ask(ModelStep.DRAFT, prompt);
        return switch (draft.finish()) {
            case COMPLETE -> switch (checks.check(draft.text(), request, review)) {
                case PlanChecks.Rejected rejected -> {
                    String code = rejected.stage() == PlanChecks.Stage.SAFETY ? "PLAN_NOT_ALLOWED" : "INVALID_OUTPUT";
                    yield rejected.mayImprove() ? new JobOutcome.Retry(code, rejected.details())
                            : new JobOutcome.Failed(code, rejected.details());
                }
                case PlanChecks.Passed passed -> new JobOutcome.Succeeded(() -> save(job, request, passed),
                        new JobOutcome.Reviewed(safety.version(), passed.healthNotice()));
            };
            case TRUNCATED -> new JobOutcome.Retry("OUTPUT_TRUNCATED", PlanChecks.truncated());
            case REFUSED -> new JobOutcome.Failed("MODEL_REFUSED", null);
            case UNKNOWN -> new JobOutcome.Retry("MODEL_STOPPED", null);
        };
    }

    /** Kept with the job from the moment it is made, so that no failure after it can lose it. */
    private final class Note implements SafetyReview.HealthNote {

        private final Job job;
        private boolean made;

        Note(Job job) {
            this.job = job;
            this.made = job.healthRelated();
        }

        @Override
        public boolean isMade() {
            return made;
        }

        @Override
        public void make() {
            if (!made) {
                store.noteHealth(job.id(), job.leaseOwner());
                made = true;
            }
        }
    }

    /** Runs in the transaction that ends the job, which is locked already. The user comes next, then the roadmap. */
    private UUID save(Job job, PlanRequest request, PlanChecks.Passed passed) {
        learners.lock(job.userId());
        UUID version = plans.saveGenerated(job.userId(), request.topic(), passed.plan()).versionId();
        if (job.keySource() == KeySource.OWN || passed.isAboutHealth()) {
            // An own key's user paid for it, with a provider account whose handling of data we do not know. It stays
            // theirs, and so does anything about health.
            return version;
        }
        // Only then did the model see nothing but what others would look the plan up by.
        ShareableRequest.screen(request).shareable().ifPresent(shareable -> events.publishEvent(
                new PlanGenerated(job.id(), shareable, versions.of(job.model()).orElseThrow(), passed.plan(), passed.approval())));
        return version;
    }
}
