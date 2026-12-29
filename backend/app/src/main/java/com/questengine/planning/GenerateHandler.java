package com.questengine.planning;

import com.questengine.blueprint.GeneratedPlans;
import com.questengine.identity.Learners;
import com.questengine.planning.GeneratorPrompt.Prompt;
import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelCalls.CallFailedException;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Generates a plan (project plan, section 7, steps 2 to 5). One run is one attempt: it has the request reviewed, asks the
 * model for a draft once at most, checks the draft, and leaves saving it to the step that ends the job.
 *
 * <p>It is switched off, so that jobs stay in the queue, unless there are a safety review and a real model that our key
 * or a user's own can pay for. Nothing runs without the review, whatever the settings say.
 */
@Component
class GenerateHandler implements JobHandler {

    private final ModelChoices choices;
    private final ModelCalls calls;
    private final GeneratorPrompt prompts;
    private final PlanChecks checks;
    private final SafetyReview safety;
    private final GeneratedPlans plans;
    private final Learners learners;
    private final ApplicationEventPublisher events;

    GenerateHandler(ModelChoices choices, ModelCalls calls, GeneratorPrompt prompts, PlanChecks checks,
            ObjectProvider<SafetyReview> safety, GeneratedPlans plans, Learners learners,
            ApplicationEventPublisher events) {
        this.choices = choices;
        this.calls = calls;
        this.prompts = prompts;
        this.checks = checks;
        this.safety = safety.getIfAvailable();
        this.plans = plans;
        this.learners = learners;
        this.events = events;
    }

    @Override
    public JobKind kind() {
        return JobKind.GENERATE;
    }

    @Override
    public boolean enabled() {
        return safety != null && (choices.ours().isPresent() || !choices.own().isEmpty());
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
        int room = attempt.room(ModelStep.DRAFT);
        if (safety.request(request) instanceof SafetyReview.Refused refused) {
            return new JobOutcome.Failed("REQUEST_NOT_ALLOWED", PlanChecks.details(refused));
        }
        Prompt prompt = prompts.of(request, job.retryErrors(), room).orElse(null);
        if (prompt == null) {
            return new JobOutcome.Failed("INPUT_TOO_LARGE", null);
        }
        Answered draft = attempt.ask(ModelStep.DRAFT, prompt);
        return switch (draft.finish()) {
            case COMPLETE -> switch (checks.check(draft.text(), request, safety)) {
                case PlanChecks.Rejected rejected -> new JobOutcome.Retry(
                        rejected.stage() == PlanChecks.Stage.SAFETY ? "PLAN_NOT_ALLOWED" : "INVALID_OUTPUT",
                        rejected.details());
                case PlanChecks.Passed passed -> new JobOutcome.Succeeded(() -> save(job, request, passed));
            };
            case TRUNCATED -> new JobOutcome.Retry("OUTPUT_TRUNCATED", PlanChecks.truncated());
            case REFUSED -> new JobOutcome.Failed("MODEL_REFUSED", null);
            case UNKNOWN -> new JobOutcome.Retry("MODEL_STOPPED", null);
        };
    }

    /** Runs in the transaction that ends the job, which is locked already. The user comes next, then the roadmap. */
    private UUID save(Job job, PlanRequest request, PlanChecks.Passed passed) {
        learners.lock(job.userId());
        UUID version = plans.saveGenerated(job.userId(), request.topic(), passed.plan()).versionId();
        if (job.keySource() == KeySource.OWN) {
            // The user paid for it, with a provider account whose handling of data we do not know. It stays theirs.
            return version;
        }
        // Only then did the model see nothing but what others would look the plan up by.
        ShareableRequest.screen(request).shareable().ifPresent(shareable -> events.publishEvent(
                new PlanGenerated(job.id(), shareable, versions(job.model()), passed.plan(), passed.approval())));
        return version;
    }

    /** What a plan of this model is found by in the shared cache. */
    private PlanVersions versions(String model) {
        return new PlanVersions(model, GeneratorPrompt.VERSION, checks.version(), safety.version());
    }
}
