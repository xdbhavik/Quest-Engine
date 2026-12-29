package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.blueprint.GeneratedPlans;
import com.questengine.identity.Learners;
import com.questengine.planning.AiModels.TokenCaps;
import com.questengine.planning.GeneratorPrompt.Prompt;
import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelAnswer.NotAnswered;
import com.questengine.planning.ModelAnswer.Problem;
import com.questengine.planning.ModelClient.ModelCall;
import com.questengine.planning.SupportedModels.SupportedModel;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Generates a plan (project plan, section 7, steps 2 to 5). One run is one attempt: it asks the model once at most,
 * checks the draft, and leaves saving it to the step that ends the job.
 *
 * <p>It is switched off, so that jobs stay in the queue, unless there are a safety review and a real model that our key
 * or a user's own can pay for. Nothing runs without the review, whatever the settings say.
 */
@Component
class GenerateHandler implements JobHandler {

    private final AiModels models;
    private final SupportedModels supported;
    private final ModelChoices choices;
    private final JobKeys keys;
    private final ModelClient client;
    private final AiUsage usage;
    private final GeneratorPrompt prompts;
    private final PlanChecks checks;
    private final SafetyReview safety;
    private final GeneratedPlans plans;
    private final Learners learners;
    private final ApplicationEventPublisher events;
    private final JobStore store;
    private final RetryDelays delays;

    GenerateHandler(AiModels models, SupportedModels supported, ModelChoices choices, JobKeys keys,
            ModelClient client, AiUsage usage, GeneratorPrompt prompts, PlanChecks checks,
            ObjectProvider<SafetyReview> safety, GeneratedPlans plans, Learners learners,
            ApplicationEventPublisher events, JobStore store, RetryDelays delays) {
        this.models = models;
        this.supported = supported;
        this.choices = choices;
        this.keys = keys;
        this.client = client;
        this.usage = usage;
        this.prompts = prompts;
        this.checks = checks;
        this.safety = safety.getIfAvailable();
        this.plans = plans;
        this.learners = learners;
        this.events = events;
        this.store = store;
        this.delays = delays;
    }

    @Override
    public JobKind kind() {
        return JobKind.GENERATE;
    }

    @Override
    public boolean enabled() {
        return safety != null && (choices.ours().isPresent() || !choices.own().isEmpty());
    }

    /** What to ask, or if nothing is to be asked, why the job fails. Exactly one of {@code call} and {@code failed}. */
    private record Prepared(PlanRequest request, ModelCall call, JobKeys.Usable payer, JobOutcome.Failed failed) {

        static Prepared failed(String code, JsonNode details) {
            return new Prepared(null, null, null, new JobOutcome.Failed(code, details));
        }
    }

    @Override
    public JobOutcome handle(Job job) throws InterruptedException {
        Prepared prepared;
        try {
            prepared = prepare(job);
        } catch (RuntimeException | Error ex) {
            // Such as a safety review that broke down. No call was made, so the attempt cost nothing.
            usage.report(job, 0, 0);
            throw ex;
        }
        if (prepared.failed() != null) {
            usage.report(job, 0, 0);
            return prepared.failed();
        }
        ModelAnswer answer = client.call(prepared.call(), prepared.payer().key());
        JobOutcome outcome = switch (answer) {
            case NotAnswered none -> {
                if (none.unheard()) {
                    usage.report(job, 0, 0);
                }
                // Otherwise it may have cost something, so the attempt stays at the most it may cost.
                if (!none.problem().mayPass()) {
                    yield new JobOutcome.Failed(code(job, none.problem()), null);
                }
                yield new JobOutcome.Retry(none.problem().name(), null, none.problem().needsTime()
                        ? delays.after(job.attempts(), none.retryAfter()) : Duration.ZERO);
            }
            case Answered answered -> {
                // First of all, since the tokens are paid for whatever the answer is worth.
                if (answered.tokens() != null) {
                    usage.report(job, answered.tokens().input(), answered.tokens().output());
                }
                yield judge(job, prepared.request(), answered);
            }
        };
        keys.note(prepared.payer(), answer);
        return outcome;
    }

    /** The user can put right what is wrong with a key of their own, so that has names of its own. */
    private static String code(Job job, Problem problem) {
        if (job.keySource() == KeySource.OURS) {
            return problem.name();
        }
        return switch (problem) {
            case MODEL_KEY_REFUSED -> "OWN_KEY_REFUSED";
            case MODEL_NO_CREDIT -> "OWN_KEY_NO_CREDIT";
            default -> problem.name();
        };
    }

    /** Everything before the call. */
    private Prepared prepare(Job job) {
        PlanRequest request = GenerationInput.read(job.input()).orElse(null);
        if (request == null) {
            return Prepared.failed("INVALID_INPUT", null);
        }
        // The job keeps the model it was made with, which the settings may have dropped since.
        SupportedModel model = supported.find(job.model()).orElse(null);
        if (model == null || model.isPlaceholder()) {
            return Prepared.failed("MODEL_NOT_SUPPORTED", null);
        }
        if (safety.request(request) instanceof SafetyReview.Refused refused) {
            return Prepared.failed("REQUEST_NOT_ALLOWED", PlanChecks.details(refused));
        }
        TokenCaps caps = models.capsPerAttempt(job.model());
        Prompt prompt = prompts.of(request, job.retryErrors(), caps.input()).orElse(null);
        if (prompt == null) {
            return Prepared.failed("INPUT_TOO_LARGE", null);
        }
        // These two last, so that the key is the one the user has now and nothing else uses up the time.
        return switch (keys.forJob(job, model.provider())) {
            case JobKeys.Missing missing -> Prepared.failed(missing.code(), null);
            case JobKeys.Usable usable -> CallTime.within(store.timeLeft(job.id()))
                    .map(limit -> new Prepared(request, new ModelCall(job.model(), prompt.system(), prompt.user(),
                            prompt.schema(), caps.output(), limit), usable, null))
                    .orElseGet(() -> Prepared.failed("TIMED_OUT", null));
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
