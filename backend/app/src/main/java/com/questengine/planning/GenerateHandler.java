package com.questengine.planning;

import com.questengine.blueprint.GeneratedPlans;
import com.questengine.identity.Learners;
import com.questengine.planning.AiModels.TokenCaps;
import com.questengine.planning.GeneratorPrompt.Prompt;
import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelAnswer.NotAnswered;
import com.questengine.planning.ModelClient.ModelCall;
import com.questengine.planning.SupportedModels.SupportedModel;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Generates a plan (project plan, section 7, steps 2 to 5). One run is one attempt: it asks the model once at most,
 * checks the draft, and leaves saving it to the step that ends the job.
 *
 * <p>It is switched off, so that jobs stay in the queue, unless there are a real model, our key for it and a safety
 * review. Nothing runs without the last, whatever the settings say.
 */
@Component
class GenerateHandler implements JobHandler {

    private final AiModels models;
    private final SupportedModels supported;
    private final ProviderKeys keys;
    private final ModelClient client;
    private final AiUsage usage;
    private final GeneratorPrompt prompts;
    private final PlanChecks checks;
    private final SafetyReview safety;
    private final GeneratedPlans plans;
    private final Learners learners;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    GenerateHandler(AiModels models, SupportedModels supported, ProviderKeys keys, ModelClient client, AiUsage usage,
            GeneratorPrompt prompts, PlanChecks checks, ObjectProvider<SafetyReview> safety, GeneratedPlans plans,
            Learners learners, ApplicationEventPublisher events, Clock clock) {
        this.models = models;
        this.supported = supported;
        this.keys = keys;
        this.client = client;
        this.usage = usage;
        this.prompts = prompts;
        this.checks = checks;
        this.safety = safety.getIfAvailable();
        this.plans = plans;
        this.learners = learners;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public JobKind kind() {
        return JobKind.GENERATE;
    }

    @Override
    public boolean enabled() {
        SupportedModel model = supported.find(models.current()).orElseThrow();
        return safety != null && !model.isPlaceholder() && keys.haveOurs(model.provider());
    }

    @Override
    public JobOutcome handle(Job job) throws InterruptedException {
        PlanRequest request = GenerationInput.read(job.input()).orElse(null);
        if (request == null) {
            return withoutCall(job, new JobOutcome.Failed("INVALID_INPUT", null));
        }
        // The job keeps the model it was made with, which the settings may have dropped since.
        SupportedModel model = supported.find(job.model()).orElse(null);
        if (model == null) {
            return withoutCall(job, new JobOutcome.Failed("MODEL_NOT_SUPPORTED", null));
        }
        if (safety.request(request) instanceof SafetyReview.Refused refused) {
            return withoutCall(job, new JobOutcome.Failed("REQUEST_NOT_ALLOWED", PlanChecks.details(refused)));
        }
        TokenCaps caps = models.capsPerAttempt(job.model());
        Optional<Prompt> prompt = prompts.of(request, job.retryErrors(), caps.input());
        if (prompt.isEmpty()) {
            return withoutCall(job, new JobOutcome.Failed("INPUT_TOO_LARGE", null));
        }
        ProviderKey key = keys.forJob(job, model.provider()).orElse(null);
        if (key == null) {
            return withoutCall(job, new JobOutcome.Failed("MODEL_KEY_MISSING", null));
        }
        Optional<Duration> limit = CallTime.before(job.deadlineAt(), clock.instant());
        if (limit.isEmpty()) {
            return withoutCall(job, new JobOutcome.Failed("TIMED_OUT", null));
        }
        ModelAnswer answer = client.call(new ModelCall(job.model(), prompt.get().system(), prompt.get().user(),
                prompt.get().schema(), caps.output(), limit.get()), key);
        return switch (answer) {
            // It may have cost something all the same, so the attempt stays at the most it may cost.
            case NotAnswered none when none.problem().mayPass() ->
                    new JobOutcome.Retry(none.problem().name(), null);
            case NotAnswered none -> new JobOutcome.Failed(none.problem().name(), null);
            case Answered answered -> {
                // First of all, since the tokens are paid for whatever the answer is worth.
                if (answered.tokens() != null) {
                    usage.report(job, answered.tokens().input(), answered.tokens().output());
                }
                yield judge(job, request, answered);
            }
        };
    }

    private JobOutcome judge(Job job, PlanRequest request, Answered answer) {
        return switch (answer.finish()) {
            case COMPLETE -> switch (checks.check(answer.text(), request, safety)) {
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
        // Only then did the model see nothing but what others would look the plan up by.
        ShareableRequest.screen(request).shareable().ifPresent(shareable -> events.publishEvent(
                new PlanGenerated(job.id(), shareable, versions(job.model()), passed.plan(), passed.approval())));
        return version;
    }

    /** What a plan of this model is found by in the shared cache. */
    private PlanVersions versions(String model) {
        return new PlanVersions(model, GeneratorPrompt.VERSION, checks.version(), safety.version());
    }

    private JobOutcome withoutCall(Job job, JobOutcome outcome) {
        usage.report(job, 0, 0);
        return outcome;
    }
}
