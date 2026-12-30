package com.questengine.planning;

import com.questengine.planning.SafetyPolicy.Blocked;
import com.questengine.planning.SafetyPolicy.Refusals;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Tells a job's owner in the words of the safety policy why nothing was planned, and what a health plan is shown with
 * (tasks 2.5.3 and 2.5.4). A refusal is told in the words of the policy in force when the job is read. The notice is the
 * one that was approved when the plan was made, and stays whatever becomes of the policy. Only codes are looked at, so
 * nothing that a user or a model wrote can come back.
 */
@Component
class JobMessages {

    private final PolicyReview review;
    private final PreviewStates previews;

    JobMessages(PolicyReview review, PreviewStates previews) {
        this.review = review;
        this.previews = previews;
    }

    JobResponse describe(Job job) {
        Optional<SafetyPolicy> policy = review.policy();
        return JobResponse.of(job, policy.map(words -> message(job, words)).orElse(null),
                job.healthNotice(), previews.of(job));
    }

    /**
     * The approved disclaimer of a plan about health, null for any other. Ask only for a preview that is open: then the
     * policy in force is the one that the plan was made under.
     */
    PreviewResponse.Disclaimer disclaimer(Job job) {
        return job.healthNotice() == null ? null : review.policy()
                .map(SafetyPolicy::health)
                .map(health -> new PreviewResponse.Disclaimer(health.disclaimer().title(), health.disclaimer().text()))
                .orElse(null);
    }

    /** Null if safety had nothing to do with how the job ended. */
    private static String message(Job job, SafetyPolicy policy) {
        if (job.status() != JobStatus.FAILED || job.errorCode() == null) {
            return null;
        }
        return switch (job.errorCode()) {
            case "REQUEST_NOT_ALLOWED" -> message(reason(job), policy, policy.refusals().request());
            case "PLAN_NOT_ALLOWED" -> message(reason(job), policy, policy.refusals().plan());
            // The model would not write the draft, whatever its reason was.
            case "MODEL_REFUSED" -> policy.refusals().request();
            default -> null;
        };
    }

    /** The first is the one that the review put first. */
    private static String reason(Job job) {
        return job.errorDetails() == null ? "" : job.errorDetails().at("/problems/0/code").asText();
    }

    /** @param general for a reason that has no words of its own, such as one of an older policy */
    private static String message(String reason, SafetyPolicy policy, String general) {
        Refusals refusals = policy.refusals();
        return switch (reason) {
            case SafetyPolicy.HEALTH_UNAVAILABLE -> refusals.healthUnavailable();
            case SafetyPolicy.TARGET_OUT_OF_BOUNDS, SafetyPolicy.TARGET_WITHOUT_LIMIT -> refusals.target();
            default -> policy.blocked().stream()
                    .filter(category -> category.code().equals(reason))
                    .map(Blocked::message)
                    .findFirst()
                    .orElse(general);
        };
    }
}
