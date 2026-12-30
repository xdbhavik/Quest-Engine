package com.questengine.planning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.shared.config.QuestEngineProperties;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Every statement on the job table. All times are the database's. */
@Repository
class JobStore {

    private static final Logger log = LoggerFactory.getLogger(JobStore.class);

    /** Everything about a job, and whether its preview's time is up. */
    private static final String JOB = "*, coalesce(preview_expires_at <= now(), false) AS preview_overdue";

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final EntityManager entities;
    private final AiModels models;
    private final AiUsage usage;
    private final Allowances allowances;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;
    private final Duration saveTimeout;
    private final Duration previewLifetime;

    JobStore(JdbcClient jdbc, ObjectMapper json, EntityManager entities, AiModels models, AiUsage usage,
            Allowances allowances, ApplicationEventPublisher events, PlatformTransactionManager transactions,
            QuestEngineProperties properties) {
        this.jdbc = jdbc;
        this.json = json;
        this.entities = entities;
        this.models = models;
        this.usage = usage;
        this.allowances = allowances;
        this.events = events;
        this.transaction = new TransactionTemplate(transactions);
        this.saveTimeout = properties.jobs().saveTimeout();
        this.previewLifetime = properties.preview().lifetime();
    }

    /**
     * Empty if the user already has a job with this request key.
     *
     * @param allowance null exactly if the user's own key pays
     */
    Optional<Job> insert(UUID userId, JobKind kind, String model, KeySource keySource, UUID allowance,
            BigDecimal attemptCostMax, JsonNode input, String requestKey, Duration deadline) {
        return jdbc.sql("""
                        INSERT INTO generation_jobs (user_id, kind, model, key_source, allowance_id, attempt_cost_max,
                            input_json, client_request_key, deadline_at)
                        VALUES (:user, :kind, :model, :source, CAST(:allowance AS uuid), :cost, CAST(:input AS jsonb), :key,
                            now() + make_interval(secs => :seconds))
                        ON CONFLICT (user_id, client_request_key) DO NOTHING
                        RETURNING\s""" + JOB)
                .param("user", userId)
                .param("kind", kind.name())
                .param("model", model)
                .param("source", keySource.name())
                .param("allowance", allowance)
                .param("cost", attemptCostMax)
                .param("input", write(input))
                .param("key", requestKey)
                .param("seconds", seconds(deadline))
                .query(this::job)
                .optional();
    }

    /**
     * Writes a job that is finished already, for a plan that came from the shared cache, so that repeating, accepting,
     * rejecting and expiring are the same for it as for any other. Nothing works on it and it costs nothing: it has no
     * attempt, no usage and no allowance. Empty if the user already has a job with this request key.
     *
     * @param keySource whose key would have paid. None did
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<Job> insertCached(UUID userId, KeySource keySource, JsonNode input, String requestKey,
            ReadyPlan.Copy plan) {
        Optional<Job> cached = jdbc.sql("""
                        INSERT INTO generation_jobs (user_id, kind, status, model, key_source, attempt_cost_max, input_json,
                            client_request_key, deadline_at, result_version_id, safety_version, plan_source,
                            preview_state, preview_at, preview_expires_at)
                        VALUES (:user, 'GENERATE', 'SUCCEEDED', :model, :source, 0, CAST(:input AS jsonb), :key, now(),
                            :result, :safety, 'CACHED', 'OPEN', clock_timestamp(),
                            clock_timestamp() + make_interval(secs => :lifetime))
                        ON CONFLICT (user_id, client_request_key) DO NOTHING
                        RETURNING\s""" + JOB)
                .param("user", userId)
                .param("model", plan.versions().model())
                .param("source", keySource.name())
                .param("input", write(input))
                .param("key", requestKey)
                .param("result", plan.versionId())
                .param("safety", plan.versions().safety())
                .param("lifetime", seconds(previewLifetime))
                .query(this::job)
                .optional();
        cached.ifPresent(job -> announce(job.id()));
        return cached;
    }

    /** Says how long the user waited for a preview that was just stored, by the database's clock alone. */
    private void announce(UUID id) {
        jdbc.sql("SELECT plan_source, extract(epoch FROM preview_at - created_at) AS waited FROM generation_jobs "
                + "WHERE id = ? AND preview_state = 'OPEN'")
                .param(id)
                .query((row, number) -> new PlanReady(PlanOrigin.valueOf(row.getString("plan_source")),
                        Duration.ofMillis(row.getBigDecimal("waited").movePointRight(3).longValue())))
                .optional()
                .ifPresent(events::publishEvent);
    }

    /** Whether the user has a job with this request key, whatever it asked for. */
    boolean isKeyUsed(UUID userId, String requestKey) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM generation_jobs WHERE user_id = ? AND client_request_key = ?)")
                .params(userId, requestKey)
                .query(Boolean.class)
                .single();
    }

    /**
     * The user's job with this request key, if it asked for the same thing. Inputs are compared as JSON values. The
     * model counts only where the user chose it: the one we use may have changed since.
     */
    Optional<Job> findSameRequest(UUID userId, JobKind kind, KeySource keySource, String model, JsonNode input,
            String requestKey) {
        return jdbc.sql("""
                        SELECT %s FROM generation_jobs
                        WHERE user_id = :user AND client_request_key = :key AND kind = :kind
                          AND input_json = CAST(:input AS jsonb)
                          AND key_source = :source AND (key_source = 'OURS' OR model = :model)
                        """.formatted(JOB))
                .param("user", userId)
                .param("source", keySource.name())
                .param("model", model)
                .param("key", requestKey)
                .param("kind", kind.name())
                .param("input", write(input))
                .query(this::job)
                .optional();
    }

    Optional<Job> find(UUID id) {
        return jdbc.sql("SELECT " + JOB + " FROM generation_jobs WHERE id = ?").param(id).query(this::job).optional();
    }

    /**
     * As {@link #find}, holding the row until the transaction ends. It is the first lock of whoever decides about a
     * preview: after it come the user, the roadmap and the enrollment.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<Job> lock(UUID id) {
        return jdbc.sql("SELECT " + JOB + " FROM generation_jobs WHERE id = ? FOR UPDATE").param(id).query(this::job)
                .optional();
    }

    /** Records what accepting an open preview started. The caller holds the job. */
    @Transactional(propagation = Propagation.MANDATORY)
    void accept(UUID id, UUID enrollmentId) {
        requireOpen(id, jdbc.sql("""
                        UPDATE generation_jobs
                        SET preview_state = 'ACCEPTED', preview_decided_at = clock_timestamp(),
                            enrollment_id = :enrollment, updated_at = now()
                        WHERE id = :id AND preview_state = 'OPEN'
                        """)
                .param("enrollment", enrollmentId)
                .param("id", id)
                .update());
    }

    /** Records that an open preview was rejected or expired, and lets go of its plan. The caller holds the job. */
    @Transactional(propagation = Propagation.MANDATORY)
    void drop(UUID id, PreviewState why) {
        requireOpen(id, jdbc.sql("""
                        UPDATE generation_jobs
                        SET preview_state = :state, preview_decided_at = clock_timestamp(), result_version_id = NULL,
                            updated_at = now()
                        WHERE id = :id AND preview_state = 'OPEN'
                        """)
                .param("state", why.name())
                .param("id", id)
                .update());
    }

    /** The jobs whose preview was not decided in time, oldest first. */
    List<UUID> overduePreviews() {
        return jdbc.sql("""
                        SELECT id FROM generation_jobs WHERE preview_state = 'OPEN' AND preview_expires_at <= now()
                        ORDER BY preview_expires_at, id
                        """)
                .query(UUID.class)
                .list();
    }

    /** Holds one of them as {@link #lock} does. Empty if it is decided by now, or if someone is about to decide it. */
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<Job> lockOverdue(UUID id) {
        return jdbc.sql("SELECT " + JOB + " FROM generation_jobs WHERE id = ? AND preview_state = 'OPEN' "
                + "AND preview_expires_at <= now() FOR UPDATE SKIP LOCKED")
                .param(id)
                .query(this::job)
                .optional();
    }

    private static void requireOpen(UUID id, int changed) {
        if (changed != 1) {
            throw new IllegalStateException("The preview of job " + id + " is not open");
        }
    }

    /**
     * The time until a job's deadline, by the database clock, which set it: this instance's clock may be wrong. Zero or
     * less if it has passed, and zero if the job is gone.
     */
    @Transactional(readOnly = true)
    Duration timeLeft(UUID id) {
        return jdbc.sql("""
                        SELECT floor(extract(epoch FROM deadline_at - clock_timestamp()) * 1000)::bigint
                        FROM generation_jobs WHERE id = ?
                        """)
                .param(id)
                .query(Long.class)
                .optional()
                .map(Duration::ofMillis)
                .orElse(Duration.ZERO);
    }

    /**
     * Takes the oldest queued job of these kinds that need not wait any longer, counts the attempt, opens its usage row
     * and gives the job to the lease owner. Jobs that another worker is claiming are skipped rather than waited for.
     */
    @Transactional
    Optional<Job> claim(Collection<JobKind> kinds, UUID owner, Duration lease, int maxAttempts) {
        Optional<Job> claimed = jdbc.sql("""
                        UPDATE generation_jobs
                        SET status = 'RUNNING', attempts = attempts + 1, lease_owner = :owner,
                            lease_expires_at = now() + make_interval(secs => :seconds), not_before = NULL,
                            updated_at = now()
                        WHERE id = (
                            SELECT id FROM generation_jobs
                            WHERE status = 'QUEUED' AND kind IN (:kinds) AND deadline_at > now()
                              AND attempts < :max AND (not_before IS NULL OR not_before <= now())
                            ORDER BY created_at, id
                            FOR UPDATE SKIP LOCKED
                            LIMIT 1)
                        RETURNING\s""" + JOB)
                .param("owner", owner)
                .param("seconds", seconds(lease))
                .param("kinds", kinds.stream().map(Enum::name).toList())
                .param("max", maxAttempts)
                .query(this::job)
                .optional();
        claimed.ifPresent(job -> {
            raiseCost(job);
            usage.begin(job.id());
        });
        return claimed;
    }

    /**
     * The attempt works within today's token limits and prices, which may be higher than when the job was created. The
     * most it may cost then rises with them, for this attempt and those after it. It never falls.
     */
    private void raiseCost(Job job) {
        models.currentMaxAttemptCost(job.model()).ifPresent(cost -> jdbc.sql("""
                        UPDATE generation_jobs SET attempt_cost_max = :cost
                        WHERE id = :id AND attempt_cost_max < :cost
                        """)
                .param("cost", cost)
                .param("id", job.id())
                .update());
    }

    /**
     * Writes down for good that the job is about health, unless it is over. Whoever finds it may have lost the job
     * meanwhile, and then it holds for the attempts of others too.
     */
    void noteHealth(UUID id) {
        jdbc.sql("""
                        UPDATE generation_jobs SET health_related = true, updated_at = now()
                        WHERE id = :id AND status IN ('QUEUED', 'RUNNING')
                        """)
                .param("id", id)
                .update();
    }

    /** False if the job is no longer this owner's or its deadline has passed. */
    boolean renew(UUID id, UUID owner, Duration lease) {
        return jdbc.sql("""
                        UPDATE generation_jobs
                        SET lease_expires_at = now() + make_interval(secs => :seconds), updated_at = now()
                        WHERE id = :id AND status = 'RUNNING' AND lease_owner = :owner AND deadline_at > now()
                        """)
                .param("id", id)
                .param("owner", owner)
                .param("seconds", seconds(lease))
                .update() == 1;
    }

    /**
     * Records how an attempt ended. It is the only way to record a result. In one transaction it locks the job, checks
     * that it is still this owner's and in time, saves the result, sets the status and, if the job is over, settles its
     * allowance. A plan that a GENERATE job saved is then a preview, whose time runs from now. It writes nothing,
     * returning false, if the job is no longer this owner's or its deadline has passed, and nothing if the save step
     * throws. The database ends the transaction, and the connection with it, once it is {@code saveTimeout} old, so a
     * save that hangs cannot keep the job locked.
     */
    @Transactional
    boolean finish(UUID id, UUID owner, JobOutcome outcome, int maxAttempts) {
        // The database keeps this limit, so it holds even when the save hangs between statements.
        jdbc.sql("SELECT set_config('transaction_timeout', :limit, true)")
                .param("limit", saveTimeout.toMillis() + "ms")
                .query(String.class)
                .single();
        Optional<Boolean> health = jdbc.sql("""
                        SELECT health_related FROM generation_jobs
                        WHERE id = :id AND status = 'RUNNING' AND lease_owner = :owner AND deadline_at > now()
                        FOR UPDATE
                        """)
                .param("id", id)
                .param("owner", owner)
                .query(Boolean.class)
                .optional();
        if (health.isEmpty()) {
            return false;
        }
        if (health.get() && outcome instanceof JobOutcome.Succeeded done && done.reviewed() != null
                && done.reviewed().healthNotice() == null) {
            // An attempt that had lost the job found it after this one began, so this plan lacks the disclaimer.
            return end(id, owner, JobStatus.FAILED, null, null, "SAFETY_CHECK_FAILED", null, Duration.ZERO,
                    maxAttempts);
        }
        return switch (outcome) {
            case JobOutcome.Succeeded done -> end(id, owner, JobStatus.SUCCEEDED, save(done), done.reviewed(), null,
                    null, null, maxAttempts);
            case JobOutcome.Failed failed -> end(id, owner, JobStatus.FAILED, null, null, failed.errorCode(),
                    failed.errorDetails(), null, maxAttempts);
            case JobOutcome.Retry retry -> end(id, owner, JobStatus.FAILED, null, null, retry.errorCode(),
                    retry.errorDetails(), retry.delay(), maxAttempts);
        };
    }

    /**
     * The job's row is already locked here. So no other code may lock a user or a roadmap and then an existing job: with
     * a save that locks them after the job, the two would deadlock.
     */
    private UUID save(JobOutcome.Succeeded done) {
        if (done.result() == null) {
            return null;
        }
        UUID version = done.result().save();
        // Entities it saved must be in the database before the job can refer to them.
        entities.flush();
        return version;
    }

    /**
     * @param reviewed what the safety review of the result said, or null
     * @param wait     how long the job waits for another attempt, or null if it is to have none
     */
    private boolean end(UUID id, UUID owner, JobStatus status, UUID result, JobOutcome.Reviewed reviewed,
            String errorCode, JsonNode errorDetails, Duration wait, int maxAttempts) {
        // A retry with attempts left goes back to the queue. What was wrong goes to the next attempt, not to the user, and
        // stays for the one after it if that fails for a reason without details, such as a busy model.
        Optional<Moved> ended = jdbc.sql("""
                        UPDATE generation_jobs
                        SET status = CASE WHEN :retry AND attempts < :max THEN 'QUEUED' ELSE :status END,
                            result_version_id = CAST(:result AS uuid),
                            safety_version = CAST(:safety AS varchar), health_notice = CAST(:notice AS varchar),
                            error_code = CASE WHEN :retry AND attempts < :max THEN NULL
                                              ELSE CAST(:code AS varchar) END,
                            error_details = CASE WHEN :retry AND attempts < :max THEN NULL
                                                 ELSE CAST(:details AS jsonb) END,
                            retry_errors = CASE WHEN :retry AND attempts < :max
                                                THEN coalesce(CAST(:details AS jsonb), retry_errors) END,
                            -- No longer than leaves time for the attempt.
                            not_before = CASE WHEN :retry AND attempts < :max AND :wait > 0
                                              THEN least(now() + make_interval(secs => :wait),
                                                         deadline_at - make_interval(secs => :last)) END,
                            plan_source = CASE WHEN :preview AND kind = 'GENERATE' THEN 'GENERATED' END,
                            preview_state = CASE WHEN :preview AND kind = 'GENERATE' THEN 'OPEN' END,
                            preview_at = CASE WHEN :preview AND kind = 'GENERATE' THEN clock_timestamp() END,
                            preview_expires_at = CASE WHEN :preview AND kind = 'GENERATE'
                                                      THEN clock_timestamp() + make_interval(secs => :lifetime) END,
                            lease_owner = NULL, lease_expires_at = NULL, updated_at = now()
                        WHERE id = :id AND status = 'RUNNING' AND lease_owner = :owner AND deadline_at > now()
                        RETURNING id, status, allowance_id
                        """)
                .param("id", id)
                .param("owner", owner)
                .param("status", status.name())
                .param("result", result)
                .param("preview", result != null)
                .param("lifetime", seconds(previewLifetime))
                .param("safety", reviewed == null ? null : reviewed.safetyVersion())
                .param("notice", reviewed == null ? null : reviewed.healthNotice())
                .param("code", errorCode)
                .param("details", errorDetails == null ? null : write(errorDetails))
                .param("retry", wait != null)
                .param("wait", wait == null ? 0 : seconds(wait))
                .param("last", seconds(CallTime.LAST_START))
                .param("max", maxAttempts)
                .query(JobStore::moved)
                .optional();
        ended.ifPresent(job -> {
            close(job, status == JobStatus.SUCCEEDED ? AttemptOutcome.SUCCEEDED : AttemptOutcome.FAILED);
            announce(job.id());
        });
        return ended.isPresent();
    }

    /** A job that a worker or the sweeper moved, where to, and the allowance its unit was reserved from, or null if it took none. */
    record Moved(UUID id, JobStatus status, UUID allowance) {
    }

    /** Fails every unfinished job whose deadline has passed. A locked job is left for the next sweep. */
    List<Moved> timeOut() {
        List<UUID> late = jdbc.sql("""
                        SELECT id FROM generation_jobs
                        WHERE status IN ('QUEUED', 'RUNNING') AND deadline_at <= now()
                        ORDER BY created_at, id
                        """)
                .query(UUID.class)
                .list();
        return sweep(late, AttemptOutcome.TIMED_OUT, id -> jdbc.sql("""
                        UPDATE generation_jobs
                        SET status = 'FAILED', error_code = 'TIMED_OUT', retry_errors = NULL, not_before = NULL,
                            lease_owner = NULL, lease_expires_at = NULL, updated_at = now()
                        WHERE id = (
                            SELECT id FROM generation_jobs
                            WHERE id = :id AND status IN ('QUEUED', 'RUNNING') AND deadline_at <= now()
                            FOR UPDATE SKIP LOCKED)
                        RETURNING id, status, allowance_id
                        """)
                .param("id", id)
                .query(JobStore::moved)
                .optional());
    }

    /**
     * Takes back the jobs whose worker stopped renewing. The attempt counts, so a job that has had them all fails.
     * Running it twice, also at the same moment, moves each job once. A locked job is left for the
     * next sweep.
     */
    List<Moved> recover(int maxAttempts) {
        List<UUID> lost = jdbc.sql("""
                        SELECT id FROM generation_jobs WHERE status = 'RUNNING' AND lease_expires_at <= now()
                        ORDER BY created_at, id
                        """)
                .query(UUID.class)
                .list();
        return sweep(lost, AttemptOutcome.LEASE_EXPIRED, id -> jdbc.sql("""
                        UPDATE generation_jobs
                        SET status = CASE WHEN attempts < :max THEN 'QUEUED' ELSE 'FAILED' END,
                            error_code = CASE WHEN attempts < :max THEN NULL ELSE 'LEASE_EXPIRED' END,
                            retry_errors = CASE WHEN attempts < :max THEN retry_errors END,
                            lease_owner = NULL, lease_expires_at = NULL, updated_at = now()
                        WHERE id = (
                            SELECT id FROM generation_jobs
                            WHERE id = :id AND status = 'RUNNING' AND lease_expires_at <= now()
                            FOR UPDATE SKIP LOCKED)
                        RETURNING id, status, allowance_id
                        """)
                .param("id", id)
                .param("max", maxAttempts)
                .query(JobStore::moved)
                .optional());
    }

    /**
     * Moves each job in a transaction of its own, which checks again that the job is due. So a job that cannot be moved
     * or settled holds up no other, and no two sweeps can each hold an allowance the other wants. Such a job stays as it
     * is, unsettled, and is tried again by every sweep until its cause is repaired.
     */
    private List<Moved> sweep(List<UUID> due, AttemptOutcome outcome, Function<UUID, Optional<Moved>> move) {
        List<Moved> done = new ArrayList<>();
        for (UUID id : due) {
            try (JobLog ignored = JobLog.of(id)) {
                transaction.execute(status -> {
                    Optional<Moved> moved = move.apply(id);
                    moved.ifPresent(job -> close(job, outcome));
                    return moved;
                }).ifPresent(done::add);
            } catch (CannotCreateTransactionException ex) {
                // No database. Each of the other jobs would wait for it in vain.
                throw ex;
            } catch (RuntimeException ex) {
                // Only the type: a database message can repeat the row.
                log.error("Could not sweep job {}: {}", id, ex.getClass().getName());
            }
        }
        return done;
    }

    /** What follows from moving a job, in the same transaction: its usage row first, then its allowance. */
    private void close(Moved job, AttemptOutcome outcome) {
        usage.end(job.id(), outcome);
        allowances.settle(job);
    }

    /** Gives back a job that this owner will not finish. The attempt counts. */
    @Transactional
    Optional<Moved> release(UUID id, UUID owner, int maxAttempts) {
        Optional<Moved> moved = jdbc.sql("""
                        UPDATE generation_jobs
                        SET status = CASE WHEN attempts < :max THEN 'QUEUED' ELSE 'FAILED' END,
                            error_code = CASE WHEN attempts < :max THEN NULL ELSE 'INTERRUPTED' END,
                            retry_errors = CASE WHEN attempts < :max THEN retry_errors END,
                            lease_owner = NULL, lease_expires_at = NULL, updated_at = now()
                        WHERE id = :id AND status = 'RUNNING' AND lease_owner = :owner
                        RETURNING id, status, allowance_id
                        """)
                .param("id", id)
                .param("owner", owner)
                .param("max", maxAttempts)
                .query(JobStore::moved)
                .optional();
        moved.ifPresent(job -> close(job, AttemptOutcome.INTERRUPTED));
        return moved;
    }

    /** Puts back a job that this owner claimed and never began. The attempt is not counted, as no work was done. */
    @Transactional
    Optional<Moved> unclaim(UUID id, UUID owner) {
        Optional<Moved> moved = jdbc.sql("""
                        UPDATE generation_jobs
                        SET status = 'QUEUED', attempts = attempts - 1, lease_owner = NULL, lease_expires_at = NULL,
                            updated_at = now()
                        WHERE id = :id AND status = 'RUNNING' AND lease_owner = :owner
                        RETURNING id, status, allowance_id
                        """)
                .param("id", id)
                .param("owner", owner)
                .query(JobStore::moved)
                .optional();
        moved.ifPresent(job -> usage.cancel(job.id()));
        return moved;
    }

    private static Moved moved(ResultSet row, int number) throws SQLException {
        return new Moved(row.getObject("id", UUID.class), JobStatus.valueOf(row.getString("status")),
                row.getObject("allowance_id", UUID.class));
    }

    private static double seconds(Duration duration) {
        return duration.toMillis() / 1000.0;
    }

    private String write(JsonNode node) {
        try {
            return json.writeValueAsString(node);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("A job value cannot be written as JSON");
        }
    }

    private JsonNode details(String stored) throws JsonProcessingException {
        return stored == null ? null : json.readTree(stored);
    }

    private static Preview preview(ResultSet row) throws SQLException {
        String state = row.getString("preview_state");
        return state == null ? null : new Preview(PlanOrigin.valueOf(row.getString("plan_source")),
                PreviewState.valueOf(state), row.getTimestamp("preview_expires_at").toInstant(),
                row.getBoolean("preview_overdue"), row.getObject("enrollment_id", UUID.class));
    }

    private Job job(ResultSet row, int number) throws SQLException {
        try {
            return new Job(
                    row.getObject("id", UUID.class),
                    row.getObject("user_id", UUID.class),
                    JobKind.valueOf(row.getString("kind")),
                    row.getString("model"),
                    KeySource.valueOf(row.getString("key_source")),
                    JobStatus.valueOf(row.getString("status")),
                    row.getInt("attempts"),
                    json.readTree(row.getString("input_json")),
                    row.getObject("result_version_id", UUID.class),
                    row.getString("error_code"),
                    details(row.getString("error_details")),
                    details(row.getString("retry_errors")),
                    row.getString("safety_version"),
                    row.getBoolean("health_related"),
                    row.getString("health_notice"),
                    preview(row),
                    row.getObject("lease_owner", UUID.class),
                    row.getTimestamp("deadline_at").toInstant(),
                    row.getTimestamp("created_at").toInstant(),
                    row.getTimestamp("updated_at").toInstant());
        } catch (JsonProcessingException ex) {
            // The columns are jsonb, so this cannot happen. The message would repeat the input.
            throw new IllegalStateException("A stored job cannot be read");
        }
    }
}
