package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.identity.Learners;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.error.ApiException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Creating planning jobs. */
@Service
public class JobService {

    static final int MAX_KEY_LENGTH = 128;

    private static final Logger log = LoggerFactory.getLogger(JobService.class);

    /** The job for a request, and whether this call created it. Only the creating call reserved allowance. */
    public record Submission(Job job, boolean created) {
    }

    private final JobStore store;
    private final Allowances allowances;
    private final QuestEngineProperties.Jobs settings;
    private final AiModels models;
    private final SpendLimit spending;
    private final ModelChoices choices;
    private final OwnKeyRules ownKeys;
    private final Learners learners;

    JobService(JobStore store, Allowances allowances, AiModels models, SpendLimit spending, ModelChoices choices,
            OwnKeyRules ownKeys, Learners learners, QuestEngineProperties properties) {
        this.store = store;
        this.allowances = allowances;
        this.settings = properties.jobs();
        this.models = models;
        this.spending = spending;
        this.choices = choices;
        this.ownKeys = ownKeys;
        this.learners = learners;
    }

    /**
     * Queues a job for the configured model, paid for with our key, and reserves one unit of the user's allowance for
     * it, or returns the job the user already has for this request key, whatever its state and at no charge. It joins the
     * caller's transaction, so job and reservation are committed or rolled back together. The deadline runs from now.
     *
     * <p>In a larger transaction, make this the last step: until the end it holds the user's allowance and keeps every
     * other new job waiting. Check the rate limit before the transaction begins.
     *
     * @param requestKey chosen by the client and repeated when it retries one request
     * @throws ApiException a 409 if the key was used for another kind of job or other input, a 400 if the key or the
     *     input holds a NUL character, which cannot be stored, a 429 {@code ALLOWANCE_EXHAUSTED}, or a 503
     *     {@code GENERATION_UNAVAILABLE} if the day's spend limit is reached. Each rolls the transaction back
     */
    @Transactional
    public Submission submit(UUID userId, JobKind kind, JsonNode input, String requestKey) {
        requireValid(userId, kind, input, requestKey);
        // Before the settings are asked, which may have changed since: a repeat gets its job all the same.
        return repeated(userId, kind, input, requestKey, KeySource.OURS, null)
                .orElseGet(() -> submitOurs(userId, kind, input, requestKey));
    }

    private Submission submitOurs(UUID userId, JobKind kind, JsonNode input, String requestKey) {
        String model = models.current();
        UUID allowance = allowances.current(userId, model);
        return create(userId, kind, input, requestKey, KeySource.OURS, model, allowance, job -> {
            allowances.reserve(allowance, models.plansPerMonth(model));
            spending.check();
        });
    }

    /**
     * The same with a choice of key and model. With the user's own key the job takes nothing from their allowance and
     * does not count towards our spend limit, and the model is the one they chose. The user's row is then locked first,
     * so that their requests take turns.
     *
     * @param model a name from {@link ModelChoices}. With our key it may be null, for the one in use
     * @throws ApiException what the other method throws, a 400 {@code MODEL_NOT_SUPPORTED}, a 409
     *     {@code OWN_KEY_MISSING} if the user has saved no key for the model's provider or {@code OWN_KEY_BUSY} if
     *     another job of theirs is not finished, or a 429 {@code OWN_KEY_DAY_LIMIT}
     */
    @Transactional
    public Submission submit(UUID userId, JobKind kind, JsonNode input, String requestKey, KeySource keySource,
            String model) {
        requireValid(userId, kind, input, requestKey);
        Optional<Submission> repeated = repeated(userId, kind, input, requestKey, keySource, model);
        if (repeated.isPresent()) {
            return repeated.get();
        }
        String chosen = choices.require(keySource, model);
        if (keySource == KeySource.OURS) {
            return submitOurs(userId, kind, input, requestKey);
        }
        learners.lock(userId);
        return create(userId, kind, input, requestKey, KeySource.OWN, chosen, null,
                job -> {
                    ownKeys.requireSaved(userId, chosen);
                    ownKeys.requireWithinLimits(userId, chosen);
                });
    }

    /**
     * The job that an earlier request with this key made, whatever has become of it, or empty if the key is new. For a
     * caller that has other things to try before it submits one. It holds the user's row, so that no job with the key
     * comes in between.
     *
     * @throws ApiException a 409 if the key was used for something else, or a 400 as {@link #submit} does
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<Job> earlier(UUID userId, JobKind kind, JsonNode input, String requestKey, KeySource keySource,
            String model) {
        requireValid(userId, kind, input, requestKey);
        Optional<Job> same = repeated(userId, kind, input, requestKey, keySource, model).map(Submission::job);
        if (same.isEmpty() && store.isKeyUsed(userId, requestKey)) {
            throw keyUsed();
        }
        return same;
    }

    /** Writes down that the user was given a copy of a shared plan, as a job that is finished and cost nothing. */
    @Transactional(propagation = Propagation.MANDATORY)
    Job cached(UUID userId, JsonNode input, String requestKey, KeySource keySource, ReadyPlan.Copy plan) {
        requireValid(userId, JobKind.GENERATE, input, requestKey);
        return store.insertCached(userId, keySource, input, requestKey, plan).orElseThrow(JobService::keyUsed);
    }

    private static ApiException keyUsed() {
        return ApiException.conflict("This request key was already used for a different request.", Map.of());
    }

    /** The job of an earlier request that asked for the same, a model included if this one names it. */
    private Optional<Submission> repeated(UUID userId, JobKind kind, JsonNode input, String requestKey,
            KeySource keySource, String model) {
        return store.findSameRequest(userId, kind, keySource, model, input, requestKey)
                .filter(job -> model == null || model.equals(job.model()))
                .map(job -> new Submission(job, false));
    }

    /** @param conditions what a new job must meet. If it throws, the job is rolled back; a repeat is not asked again */
    private Submission create(UUID userId, JobKind kind, JsonNode input, String requestKey, KeySource keySource,
            String model, UUID allowance, Consumer<Job> conditions) {
        return store.insert(userId, kind, model, keySource, allowance, models.maxAttemptCost(model), input, requestKey,
                        settings.deadline())
                .map(job -> {
                    conditions.accept(job);
                    try (JobLog ignored = JobLog.of(job.id())) {
                        log.info("Queued a {} job", kind);
                    }
                    return new Submission(job, true);
                })
                // A statement of its own, so it sees the job that a simultaneous request has just committed.
                .orElseGet(() -> store.findSameRequest(userId, kind, keySource, model, input, requestKey)
                        .map(job -> new Submission(job, false))
                        .orElseThrow(JobService::keyUsed));
    }

    private static void requireValid(UUID userId, JobKind kind, JsonNode input, String requestKey) {
        Objects.requireNonNull(userId);
        Objects.requireNonNull(kind);
        Objects.requireNonNull(input);
        if (requestKey == null || requestKey.isBlank() || requestKey.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException("The request key must hold 1 to " + MAX_KEY_LENGTH + " characters");
        }
        requireStorable("requestKey", requestKey.indexOf('\0') >= 0);
        requireStorable("input", NulCharacters.in(input));
    }

    /** The same shape as a failed field rule. */
    private static void requireStorable(String field, boolean holdsNul) {
        if (holdsNul) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Some fields are not valid.",
                    Map.of("fields", List.of(Map.of("field", field, "message", "must not contain a NUL character"))));
        }
    }
}
