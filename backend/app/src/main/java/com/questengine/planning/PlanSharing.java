package com.questengine.planning;

import com.questengine.blueprint.GeneratedPlans;
import com.questengine.identity.SharingConsent;
import com.questengine.shared.config.QuestEngineProperties;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Puts a newly generated plan in the shared cache, if everything allows it (tasks 2.2.3, 2.2.4 and 2.2.6). It runs after
 * the job's result is committed and in a transaction of its own, so whatever happens here the user keeps the plan.
 */
@Component
class PlanSharing {

    private static final Logger log = LoggerFactory.getLogger(PlanSharing.class);

    private final QuestEngineProperties.PlanCache settings;
    private final JobStore jobs;
    private final SharingConsent consent;
    private final GeneratedPlans plans;
    private final PlanCache cache;
    private final TransactionTemplate transaction;

    PlanSharing(QuestEngineProperties properties, JobStore jobs, SharingConsent consent, GeneratedPlans plans,
            PlanCache cache, PlatformTransactionManager transactions) {
        this.settings = properties.planCache();
        this.jobs = jobs;
        this.consent = consent;
        this.plans = plans;
        this.cache = cache;
        this.transaction = new TransactionTemplate(transactions);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // The worker waits for this, so it may take no longer than saving the result did.
        this.transaction.setTimeout((int) Math.max(1, properties.jobs().saveTimeout().toSeconds()));
    }

    @TransactionalEventListener
    void on(PlanGenerated event) {
        try {
            share(event);
        } catch (Throwable ex) {
            // Only the type: a message can repeat the plan.
            log.error("The plan of job {} could not be shared: {}", event.jobId(), ex.getClass().getName());
        }
    }

    private void share(PlanGenerated event) {
        if (!settings.enabled() || event.approval() == null
                || !event.approval().covers(event.plan(), event.versions())) {
            return;
        }
        Optional<ShareablePlan> plan = ShareablePlan.screen(event.plan()).shareable()
                .filter(screened -> plans.isValid(screened.blueprint()));
        if (plan.isEmpty()) {
            log.info("The plan of job {} stays private: it did not pass the checks for sharing", event.jobId());
            return;
        }
        transaction.executeWithoutResult(status -> {
            // Read without a lock: a job that succeeded no longer changes.
            Job job = jobs.find(event.jobId()).orElse(null);
            if (job == null || job.kind() != JobKind.GENERATE || job.status() != JobStatus.SUCCEEDED
                    || job.keySource() != KeySource.OURS) {
                return;
            }
            if (consent.since(job.userId()).filter(since -> since.isBefore(job.createdAt())).isPresent()) {
                Optional<UUID> entry = cache.add(event.request(), event.versions(), plan.get());
                entry.ifPresent(id -> cache.addContributor(id, job.userId()));
            }
        });
    }
}
