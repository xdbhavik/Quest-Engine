package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.error.ApiException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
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

    JobService(JobStore store, Allowances allowances, AiModels models, SpendLimit spending,
            QuestEngineProperties properties) {
        this.store = store;
        this.allowances = allowances;
        this.settings = properties.jobs();
        this.models = models;
        this.spending = spending;
    }

    /**
     * Queues a job for the configured model and reserves one unit of the user's allowance for it, or returns the job the
     * user already has for this request key, whatever its state and at no charge. It joins the caller's transaction, so
     * job and reservation are committed or rolled back together. The deadline runs from now.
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
        Objects.requireNonNull(userId);
        Objects.requireNonNull(kind);
        Objects.requireNonNull(input);
        if (requestKey == null || requestKey.isBlank() || requestKey.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException("The request key must hold 1 to " + MAX_KEY_LENGTH + " characters");
        }
        requireStorable("requestKey", requestKey.indexOf('\0') >= 0);
        requireStorable("input", NulCharacters.in(input));
        String model = models.current();
        UUID allowance = allowances.current(userId, model);
        return store.insert(userId, kind, model, KeySource.OURS, allowance, models.maxAttemptCost(model), input, requestKey,
                        settings.deadline())
                .map(job -> {
                    allowances.reserve(allowance, models.plansPerMonth(model));
                    spending.check();
                    try (JobLog ignored = JobLog.of(job.id())) {
                        log.info("Queued a {} job", kind);
                    }
                    return new Submission(job, true);
                })
                // A statement of its own, so it sees the job that a simultaneous request has just committed.
                .orElseGet(() -> store.findSameRequest(userId, kind, input, requestKey)
                        .map(job -> new Submission(job, false))
                        .orElseThrow(() -> ApiException.conflict(
                                "This request key was already used for a different request.", Map.of())));
    }

    /** The same shape as a failed field rule. */
    private static void requireStorable(String field, boolean holdsNul) {
        if (holdsNul) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Some fields are not valid.",
                    Map.of("fields", List.of(Map.of("field", field, "message", "must not contain a NUL character"))));
        }
    }
}
