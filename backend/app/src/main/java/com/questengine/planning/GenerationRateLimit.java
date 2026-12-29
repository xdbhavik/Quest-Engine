package com.questengine.planning;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Policy;
import com.questengine.shared.error.ApiException;
import com.questengine.shared.web.RateLimiter;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * How often one address and one user may ask for a plan (project plan, sections 7 and 10). It is separate from the
 * allowance: every request counts, whatever comes of it, and none is given back. Every endpoint that can start a job
 * calls this first.
 */
@Component
class GenerationRateLimit {

    private final RateLimiter limiter;
    private final Policy policy;

    GenerationRateLimit(RateLimiter limiter, QuestEngineProperties properties) {
        this.limiter = limiter;
        this.policy = properties.rateLimits().generation();
    }

    /**
     * Counts one request.
     *
     * @throws ApiException a 429 {@code TOO_MANY_REQUESTS} if the address or the user is past its limit
     * @throws IllegalStateException inside a transaction, which would hold one connection while waiting for another
     */
    void check(String clientAddress, UUID userId) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Check the rate limit before the transaction begins");
        }
        limiter.check("generation", policy, clientAddress, userId.toString());
    }
}
