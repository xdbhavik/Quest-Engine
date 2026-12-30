package com.questengine.planning;

import com.questengine.shared.error.ApiException;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * What a preview is now, which can differ from what is stored: its time may be up before the clean-up has run, and the
 * safety policy may have changed since (record 0051). Everything that shows or accepts one asks here.
 */
@Component
class PreviewStates {

    private final SafetyReview safety;

    PreviewStates(SafetyReview safety) {
        this.safety = safety;
    }

    /** Null if the job has no preview. */
    PreviewState of(Job job) {
        Preview preview = job.preview();
        if (preview == null) {
            return null;
        }
        if (preview.state() != PreviewState.OPEN) {
            return preview.state();
        }
        if (preview.overdue()) {
            return PreviewState.EXPIRED;
        }
        return safety.inForce() && safety.version().equals(job.safetyVersion()) ? PreviewState.OPEN
                : PreviewState.OUTDATED;
    }

    /** What to answer where an open preview is needed and this is none. It names the state and nothing of the plan. */
    ApiException unavailable(Job job) {
        PreviewState state = of(job);
        Map<String, Object> details = new HashMap<>();
        details.put("state", state == null ? "NONE" : state.name());
        if (state == PreviewState.ACCEPTED) {
            details.put("enrollmentId", job.preview().enrollmentId());
        }
        return new ApiException(HttpStatus.CONFLICT, "PREVIEW_UNAVAILABLE", "This plan is not open for a decision.",
                details);
    }
}
