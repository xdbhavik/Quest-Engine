package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.error.ApiException;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creating planning jobs. */
@Service
public class JobService {

    static final int MAX_KEY_LENGTH = 128;

    private static final Logger log = LoggerFactory.getLogger(JobService.class);

    /** The job for a request, and whether this call created it. Only the creating call may charge for it. */
    public record Submission(Job job, boolean created) {
    }

    private final JobStore store;
    private final QuestEngineProperties.Jobs settings;

    JobService(JobStore store, QuestEngineProperties properties) {
        this.store = store;
        this.settings = properties.jobs();
    }

    /**
     * Queues a job, or returns the one the user already has for this request key, whatever its state. It joins the
     * caller's transaction, so a reservation made with it is committed or rolled back together with the job. The
     * deadline runs from now.
     *
     * @param requestKey chosen by the client and repeated when it retries one request
     * @throws ApiException a 409 if the key was used for another kind of job or other input
     */
    @Transactional
    public Submission submit(UUID userId, JobKind kind, JsonNode input, String requestKey) {
        Objects.requireNonNull(userId);
        Objects.requireNonNull(kind);
        Objects.requireNonNull(input);
        if (requestKey == null || requestKey.isBlank() || requestKey.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException("The request key must hold 1 to " + MAX_KEY_LENGTH + " characters");
        }
        return store.insert(userId, kind, input, requestKey, settings.deadline())
                .map(job -> {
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
}
