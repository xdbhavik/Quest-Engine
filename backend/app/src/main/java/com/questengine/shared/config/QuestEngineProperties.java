package com.questengine.shared.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/**
 * Tunable limits. Values live in application.yml, and a missing or invalid value stops startup.
 */
@Validated
@ConfigurationProperties("quest-engine")
public record QuestEngineProperties(
        @NotNull @Valid Graph graph,
        @NotNull @Valid DailyBudget dailyBudget,
        @NotNull @Valid RateLimits rateLimits,
        @NotNull @Valid RequestSize requestSize,
        @NotNull @Valid Catalog catalog) {

    /** Where the template files are, one folder for each template. */
    public record Catalog(@NotBlank String location) {
    }

    public record Graph(@Min(1) int maxNodes, @Min(1) int maxEdges) {
    }

    /** The largest request body accepted: saving a draft, and everything else. */
    public record RequestSize(@NotNull DataSize defaultMax, @NotNull DataSize draftMax) {

        @AssertTrue(message = "must be larger than zero")
        public boolean isPositive() {
            return (defaultMax == null || defaultMax.toBytes() > 0) && (draftMax == null || draftMax.toBytes() > 0);
        }
    }

    /** Default for a user who has not chosen a daily budget. */
    public record DailyBudget(@Min(1) @Max(1440) int defaultMinutes) {
    }

    /**
     * One policy for each endpoint group the project plan names in section 10. In the auth policy, the per-user limit of
     * sign-in and registration counts one email from one client address, and {@code authPerEmail} counts that email
     * from all addresses together.
     */
    public record RateLimits(
            @NotNull @Valid Policy auth,
            @NotNull @Valid Limit authPerEmail,
            @NotNull @Valid Policy generation,
            @NotNull @Valid Policy fork,
            @NotNull @Valid Policy export) {
    }

    public record Policy(@NotNull @Valid Limit perIp, @NotNull @Valid Limit perUser) {
    }

    public record Limit(@Min(1) int requests, @NotNull @DurationMin(seconds = 1) Duration window) {
    }
}
