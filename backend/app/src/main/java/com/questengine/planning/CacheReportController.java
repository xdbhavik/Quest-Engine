package com.questengine.planning;

import com.questengine.identity.CurrentUser;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Policy;
import com.questengine.shared.web.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Reports the shared plan that the caller's roadmap was copied from. It takes no text, so none can be logged. */
@RestController
class CacheReportController {

    private final CacheReports reports;
    private final CurrentUser currentUser;
    private final RateLimiter limiter;
    private final Policy limits;

    CacheReportController(CacheReports reports, CurrentUser currentUser, RateLimiter limiter,
            QuestEngineProperties properties) {
        this.reports = reports;
        this.currentUser = currentUser;
        this.limiter = limiter;
        this.limits = properties.rateLimits().cacheReport();
    }

    @PostMapping("/api/roadmaps/{id}/cache-report")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void report(@PathVariable UUID id, HttpServletRequest request) {
        // Every request counts, so that nobody can try IDs without end either.
        limiter.check("cache-report", limits, request.getRemoteAddr(), currentUser.id().toString());
        reports.report(id);
    }
}
