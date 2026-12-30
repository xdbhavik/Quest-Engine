package com.questengine.shared.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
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
        @NotNull @Valid Catalog catalog,
        @NotNull @Valid PolicyLocation policy,
        @NotNull @Valid Jobs jobs,
        @NotNull @Valid PlanCache planCache,
        @NotNull @Valid Ai ai,
        @NotNull @Valid Generation generation,
        @NotNull @Valid OwnKeys ownKeys,
        @NotNull @Valid Safety safety,
        @NotNull @Valid Preview preview) {

    /**
     * Planning jobs. A job has {@code maxAttempts} attempts and {@code deadline} from submission. A worker holds a job
     * for {@code lease} and renews it every {@code renewEvery}, looks for work every {@code poll} and runs at most
     * {@code workers} jobs at once. Recording a result may take {@code saveTimeout}, which should be at most
     * {@code lease} less {@code renewEvery}, as the lease cannot be renewed meanwhile. Expired leases and deadlines are
     * swept every {@code sweep}. On shutdown, running jobs have {@code shutdownWait} to finish. A job's event
     * stream sends a heartbeat every {@code heartbeat}, ends after {@code streamLimit}, and one user may hold
     * {@code streamsPerUser} of them on one instance. After a busy or failing provider the next attempts wait
     * {@code retryDelays} in turn, the last for any after it, or as long as the provider asks if that is longer, up to
     * {@code retryAfterMax}.
     */
    public record Jobs(
            @Min(1) int maxAttempts,
            @NotNull @DurationMin(seconds = 1) Duration deadline,
            @NotNull @DurationMin(millis = 100) Duration lease,
            @NotNull @DurationMin(millis = 10) Duration renewEvery,
            @NotNull @DurationMin(millis = 100) Duration saveTimeout,
            @NotNull @DurationMin(millis = 10) Duration poll,
            @NotNull @DurationMin(millis = 10) Duration sweep,
            @Min(1) int workers,
            @NotNull @DurationMin(millis = 0) Duration shutdownWait,
            @Min(1) int streamsPerUser,
            @NotNull @DurationMin(seconds = 1) Duration streamLimit,
            @NotNull @DurationMin(millis = 10) Duration heartbeat,
            @NotEmpty List<@NotNull @DurationMin(millis = 0) Duration> retryDelays,
            @NotNull @DurationMin(millis = 0) Duration retryAfterMax) {

        @AssertTrue(message = "renew-every must be shorter than lease")
        public boolean isRenewedInTime() {
            return lease == null || renewEvery == null || renewEvery.compareTo(lease) < 0;
        }
    }

    /** Where the template files are, one folder for each template. */
    public record Catalog(@NotBlank String location) {
    }

    /**
     * The shared plan cache. While {@code enabled} is false nothing is shared or served from it. An entry may be served
     * for {@code expiry} after it was shared; a change applies to entries shared from then on.
     */
    public record PlanCache(boolean enabled, @NotNull @DurationMin(minutes = 1) Duration expiry) {
    }

    /**
     * Plans that wait for their owner to accept them. One that is not accepted within {@code lifetime} is deleted; a
     * change applies to those made from then on.
     */
    public record Preview(@NotNull @DurationMin(minutes = 1) Duration lifetime) {
    }

    /**
     * Model calls: the {@code model} new jobs use, the most all of them together may cost in one UTC day, in US
     * dollars, and the {@code models} by name. A model stays listed while jobs that used it may still report tokens. A
     * daily limit of zero stops new jobs.
     */
    public record Ai(
            @NotBlank String model,
            @NotNull @DecimalMin("0") BigDecimal dailySpendLimit,
            @NotEmpty Map<@Pattern(regexp = "[A-Za-z0-9._:/-]{1,100}") String, @NotNull @Valid Model> models) {

        @AssertTrue(message = "model must be one of models")
        public boolean isModelListed() {
            return model == null || models == null || models.containsKey(model);
        }
    }

    /**
     * One model. A user may have {@code plansPerMonth} successful jobs in a UTC month. A whole job, all its attempts
     * together, may use {@code jobInputTokens} and {@code jobOutputTokens} for drafts; the checks of {@link Safety} come
     * on top. Prices are US dollars for a million tokens:
     * the paid price also where a free tier is used, or the spend limit would not work.
     *
     * <p>The rest is for models that take it. {@code reasoningEffort} is sent as it is, and null leaves the model's own
     * default. {@code jsonSchema} says that the provider can hold the model to a JSON schema. {@code upstream} is only
     * for OpenRouter, which needs it: the company that it passes requests on to.
     */
    public record Model(
            @Min(1) int plansPerMonth,
            @Min(1) int jobInputTokens,
            @Min(1) int jobOutputTokens,
            @NotNull @Positive BigDecimal inputPrice,
            @NotNull @Positive BigDecimal outputPrice,
            @Pattern(regexp = "[a-z]{1,20}") String reasoningEffort,
            boolean jsonSchema,
            @Pattern(regexp = "[a-z0-9-]{1,40}(/[a-z0-9-]{1,40}){0,3}") String upstream) {
    }

    /**
     * What a generated plan must be like. More nodes than {@code maxNodes} do not fit into the output that a model may
     * write in one attempt, or into the time for it. Links are kept only to {@code resourceHosts}, where
     * {@code *.example.org} stands for every site below {@code example.org}.
     */
    public record Generation(
            @Min(1) int minNodes,
            @Min(1) int maxNodes,
            @Min(1) int minNodeMinutes,
            @Min(1) @Max(10000) int maxNodeMinutes,
            @NotEmpty List<@NotNull @Pattern(regexp = "(\\*\\.)?([a-z0-9-]+\\.)+[a-z]{2,}") String> resourceHosts) {

        @AssertTrue(message = "the least must not be more than the most")
        public boolean isOrdered() {
            return minNodes <= maxNodes && minNodeMinutes <= maxNodeMinutes;
        }
    }

    /**
     * Users' own provider keys. They can be saved and used only for the {@code providers}, whose terms someone has
     * checked, so none means that the whole feature is off. It is off as well without the encryption secret number
     * {@code secretVersion}, which comes from the environment. A change of secret is applied to stored keys
     * {@code rotateEvery} so often. One user may have {@code openJobs} unfinished jobs that a key of theirs pays for,
     * and {@code plansPerDay} in one UTC day for each provider, failed ones included.
     */
    public record OwnKeys(
            @NotNull List<@NotBlank String> providers,
            @Min(1) @Max(99) int secretVersion,
            @NotNull @DurationMin(seconds = 1) Duration rotateEvery,
            @Min(1) int openJobs,
            @Min(1) int plansPerDay) {
    }

    /** Where the privacy policy and its approvals are. */
    public record PolicyLocation(@NotBlank String location) {
    }

    /**
     * The safety review of what users ask for and of what a model writes: where its policy and approvals are, and the
     * most tokens that each of the two model calls it makes in an attempt may use. An answer includes any reasoning.
     */
    public record Safety(
            @NotBlank String location,
            @NotNull @Valid Tokens requestCheck,
            @NotNull @Valid Tokens draftCheck) {
    }

    public record Tokens(@Min(1) int input, @Min(1) int output) {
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
     * One policy for each endpoint group the project plan names in section 10, for reports of shared plans and
     * for saving one's own provider key. In the auth policy, the per-user limit of
     * sign-in and registration counts one email from one client address, and {@code authPerEmail} counts that email
     * from all addresses together.
     */
    public record RateLimits(
            @NotNull @Valid Policy auth,
            @NotNull @Valid Limit authPerEmail,
            @NotNull @Valid Policy generation,
            @NotNull @Valid Policy fork,
            @NotNull @Valid Policy export,
            @NotNull @Valid Policy cacheReport,
            @NotNull @Valid Policy aiKey) {
    }

    public record Policy(@NotNull @Valid Limit perIp, @NotNull @Valid Limit perUser) {
    }

    public record Limit(@Min(1) int requests, @NotNull @DurationMin(seconds = 1) Duration window) {
    }
}
