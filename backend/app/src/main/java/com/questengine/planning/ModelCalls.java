package com.questengine.planning;

import com.questengine.planning.GeneratorPrompt.Prompt;
import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelAnswer.NotAnswered;
import com.questengine.planning.ModelAnswer.Problem;
import com.questengine.planning.ModelAnswer.Tokens;
import com.questengine.planning.ModelClient.ModelCall;
import com.questengine.planning.SupportedModels.SupportedModel;
import java.time.Duration;
import java.util.EnumSet;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Makes the model calls of an attempt and accounts for them (tasks 2.4.4 and 2.5.2). All of them go to the job's own
 * model and are paid for with the job's own kind of key, which is read again before each. They share one usage row.
 */
@Component
class ModelCalls {

    private final AiModels models;
    private final SupportedModels supported;
    private final JobKeys keys;
    private final ModelClient client;
    private final AiUsage usage;
    private final JobStore store;
    private final RetryDelays delays;

    ModelCalls(AiModels models, SupportedModels supported, JobKeys keys, ModelClient client, AiUsage usage,
            JobStore store, RetryDelays delays) {
        this.models = models;
        this.supported = supported;
        this.keys = keys;
        this.client = client;
        this.usage = usage;
        this.store = store;
        this.delays = delays;
    }

    /** A call was not made, not answered or answered with nothing of use. It says how the attempt ends. */
    static final class CallFailedException extends Exception {

        private final transient JobOutcome outcome;

        CallFailedException(JobOutcome outcome) {
            super(null, null, false, false);
            this.outcome = outcome;
        }

        JobOutcome outcome() {
            return outcome;
        }
    }

    /** What asks the job's model. Tests of what is asked have one of their own. */
    interface Asker {

        /** The most tokens that the prompt of this call may have. */
        int room(ModelStep step) throws CallFailedException;

        /**
         * Makes one call.
         *
         * @throws CallFailedException  if there is no key or no time for it, or no answer
         * @throws InterruptedException if the job was taken away meanwhile
         */
        Answered ask(ModelStep step, Prompt prompt) throws CallFailedException, InterruptedException;
    }

    /** Close it when the attempt is over, however it ended and before its outcome is recorded. */
    Attempt begin(Job job) {
        return new Attempt(job);
    }

    /**
     * The calls of one attempt. What they used is reported once, as a sum, when it is closed. Until then, and for good if
     * any call may have cost something that nobody knows, the attempt counts at the most it may cost. So a crash between
     * two calls never makes it look cheaper than it was.
     */
    final class Attempt implements Asker, AutoCloseable {

        private final Job job;
        private final Set<ModelStep> made = EnumSet.noneOf(ModelStep.class);
        private long tokensIn;
        private long tokensOut;
        private boolean known = true;

        private Attempt(Job job) {
            this.job = job;
        }

        @Override
        public int room(ModelStep step) throws CallFailedException {
            model();
            return models.caps(job.model(), step).input();
        }

        @Override
        public Answered ask(ModelStep step, Prompt prompt) throws CallFailedException, InterruptedException {
            SupportedModel model = model();
            AiModels.TokenCaps caps = models.caps(job.model(), step);
            // Either would let the attempt cost more than was reserved for it.
            if (prompt.mostTokens() > caps.input()) {
                throw new IllegalArgumentException("The prompt is too long for " + step);
            }
            if (!made.add(step)) {
                throw new IllegalStateException(step + " was already made in this attempt");
            }
            // These two last, so that the key is the one the user has now and nothing else uses up the time.
            JobKeys.Usable payer = switch (keys.forJob(job, model.provider())) {
                case JobKeys.Missing missing -> throw failed(missing.code());
                case JobKeys.Usable usable -> usable;
            };
            Duration limit = CallTime.within(step, store.timeLeft(job.id())).orElseThrow(() -> failed("TIMED_OUT"));
            boolean knownBefore = known;
            known = false;
            ModelAnswer answer = client.call(new ModelCall(job.model(), prompt.system(), prompt.user(),
                    prompt.schema(), caps.output(), limit), payer.key());
            Tokens tokens = switch (answer) {
                case Answered answered -> answered.tokens();
                case NotAnswered none -> none.unheard() ? new Tokens(0, 0) : null;
            };
            if (tokens != null && tokens.input() >= 0 && tokens.output() >= 0) {
                tokensIn += tokens.input();
                tokensOut += tokens.output();
                known = knownBefore;
            }
            keys.note(payer, answer);
            return switch (answer) {
                case Answered answered -> answered;
                case NotAnswered none -> throw new CallFailedException(outcome(none));
            };
        }

        /** The job keeps the model it was made with, which the settings may have dropped since. */
        private SupportedModel model() throws CallFailedException {
            return supported.find(job.model()).filter(model -> !model.isPlaceholder())
                    .orElseThrow(() -> failed("MODEL_NOT_SUPPORTED"));
        }

        private JobOutcome outcome(NotAnswered none) {
            Problem problem = none.problem();
            if (!problem.mayPass()) {
                return new JobOutcome.Failed(code(problem), null);
            }
            return new JobOutcome.Retry(problem.name(), null,
                    problem.needsTime() ? delays.after(job.attempts(), none.retryAfter()) : Duration.ZERO);
        }

        /** The user can put right what is wrong with a key of their own, so that has names of its own. */
        private String code(Problem problem) {
            if (job.keySource() == KeySource.OURS) {
                return problem.name();
            }
            return switch (problem) {
                case MODEL_KEY_REFUSED -> "OWN_KEY_REFUSED";
                case MODEL_NO_CREDIT -> "OWN_KEY_NO_CREDIT";
                default -> problem.name();
            };
        }

        private static CallFailedException failed(String code) {
            return new CallFailedException(new JobOutcome.Failed(code, null));
        }

        /** An attempt that made no call cost nothing, and is reported as that. */
        @Override
        public void close() {
            if (known && Math.max(tokensIn, tokensOut) <= Integer.MAX_VALUE) {
                usage.report(job, (int) tokensIn, (int) tokensOut);
            }
        }
    }
}
