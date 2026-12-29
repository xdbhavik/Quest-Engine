package com.questengine.planning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.blueprint.GeneratedPlans;
import com.questengine.blueprint.PlanBlueprint;
import com.questengine.shared.config.QuestEngineProperties;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The entries of the shared cache (tasks 2.2.2 and 2.2.7). It decides which entry answers a request and for how long;
 * whether a user may share is for the caller. Times come from the database clock. An entry is locked after the user and
 * the roadmap, never before.
 */
@Component
class PlanCache {

    private static final Logger log = LoggerFactory.getLogger(PlanCache.class);

    /** The whole key. The matching is exact. Minutes a day and the target date are not in it: enrollment adjusts. */
    private static final String KEY = """
            topic = :topic AND starting_level = :level AND language = :language AND cost = :cost AND model = :model
            AND generator_version = :generator AND validation_version = :validation AND safety_version = :safety
            """;

    /** A plan and the entry it came from. */
    record Cached(UUID entryId, PlanBlueprint blueprint) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final CacheEvents events;
    private final GeneratedPlans plans;
    private final QuestEngineProperties.PlanCache settings;
    private final Counter hits;
    private final Counter misses;

    PlanCache(JdbcClient jdbc, ObjectMapper json, CacheEvents events, GeneratedPlans plans,
            MeterRegistry meters, QuestEngineProperties properties) {
        this.jdbc = jdbc;
        this.json = json;
        this.events = events;
        this.plans = plans;
        this.settings = properties.planCache();
        this.hits = lookups(meters, "hit");
        this.misses = lookups(meters, "miss");
    }

    // Both are registered at once, so that a rate can be drawn before the first hit.
    private static Counter lookups(MeterRegistry meters, String result) {
        return Counter.builder("quest_engine.plan.cache.lookups")
                .description("Lookups in the shared plan cache, by whether an entry was found")
                .tag("result", result)
                .register(meters);
    }

    /**
     * The entry for this request, if there is one that may be served now. It is locked against being withdrawn or
     * removed until the caller's transaction ends. It is checked again, by the rules of today, and one that no longer
     * passes is a miss. While the cache is switched off nothing is found or counted.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<Cached> find(ShareableRequest request, PlanVersions versions) {
        if (!settings.enabled()) {
            return Optional.empty();
        }
        Optional<Cached> found = jdbc.sql("SELECT id, blueprint FROM plan_cache WHERE " + KEY
                        + " AND state = 'ACTIVE' AND expires_at > now() FOR SHARE")
                .params(key(request, versions))
                .query((row, n) -> read(row.getObject("id", UUID.class), row.getString("blueprint")))
                .optional()
                .flatMap(entry -> entry);
        (found.isPresent() ? hits : misses).increment();
        return found;
    }

    /**
     * Adds an entry and logs that it was shared. Empty if nothing was added: the cache is switched off, or this key has
     * an entry already, which also a reported or withdrawn one is until it expires.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<UUID> add(ShareableRequest request, PlanVersions versions, ShareablePlan plan) {
        if (!settings.enabled()) {
            return Optional.empty();
        }
        Map<String, Object> key = key(request, versions);
        // Otherwise one that expired since the last clean-up would be in the way.
        jdbc.sql("DELETE FROM plan_cache WHERE " + KEY + " AND expires_at <= now()").params(key).update();
        Optional<UUID> added = jdbc.sql("""
                        INSERT INTO plan_cache (topic, starting_level, language, cost, model, generator_version,
                                                validation_version, safety_version, blueprint, expires_at)
                        VALUES (:topic, :level, :language, :cost, :model, :generator, :validation, :safety,
                                CAST(:blueprint AS jsonb), now() + make_interval(secs => :seconds))
                        ON CONFLICT ON CONSTRAINT plan_cache_key DO NOTHING
                        RETURNING id
                        """)
                .params(key)
                .param("blueprint", write(plan.blueprint()))
                .param("seconds", settings.expiry().toSeconds())
                .query(UUID.class)
                .optional();
        added.ifPresent(id -> events.record(id, CacheEvents.Kind.SHARED, null, null));
        return added;
    }

    /** Records who shared an entry, only so that it can be removed again. Nothing returns this. */
    @Transactional(propagation = Propagation.MANDATORY)
    void addContributor(UUID entryId, UUID userId) {
        jdbc.sql("INSERT INTO cache_contributions (entry_id, user_id) VALUES (?, ?)").params(entryId, userId).update();
    }

    /**
     * Stops serving an entry until an operator restores or withdraws it. One that is being served is waited for. False
     * if it was not being served any more.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    boolean suspend(UUID entryId) {
        return jdbc.sql("UPDATE plan_cache SET state = 'REPORTED', updated_at = now() "
                + "WHERE id = ? AND state = 'ACTIVE'").param(entryId).update() == 1;
    }

    /**
     * Stops sharing whatever a user shared and logs each entry that was not withdrawn before. An active entry is
     * deleted. One that was reported or withdrawn stays until it expires, without its plan and without the user, so
     * that leaving does not let a plan that was taken down be shared again. The caller holds the user's row, so none is
     * being added. An entry that is being served is waited for, and that copy stays. It works while the cache is
     * switched off too.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void removeContributions(UUID userId, CacheEvents.Reason reason) {
        // Locked in one order, so that two transactions that lock several never wait for each other.
        List<UUID> shared = jdbc.sql("""
                        SELECT p.id, p.state FROM plan_cache p JOIN cache_contributions c ON c.entry_id = p.id
                        WHERE c.user_id = ? ORDER BY p.id FOR UPDATE OF p
                        """)
                .param(userId)
                .query((row, n) -> "WITHDRAWN".equals(row.getString("state")) ? Optional.<UUID>empty()
                        : Optional.of(row.getObject("id", UUID.class)))
                .list().stream()
                .flatMap(Optional::stream)
                .toList();
        shared.forEach(id -> events.record(id, CacheEvents.Kind.WITHDRAWN, reason, null));
        String theirs = " AND id IN (SELECT entry_id FROM cache_contributions WHERE user_id = ?)";
        jdbc.sql("DELETE FROM plan_cache WHERE state = 'ACTIVE'" + theirs).param(userId).update();
        jdbc.sql("UPDATE plan_cache SET state = 'WITHDRAWN', blueprint = NULL, updated_at = now() "
                + "WHERE state = 'REPORTED'" + theirs).param(userId).update();
        jdbc.sql("DELETE FROM cache_contributions WHERE user_id = ?").param(userId).update();
    }

    /**
     * Expired entries are never served, whether or not this has run. It runs while the cache is switched off too. An
     * entry that is locked is left for the next run, so this waits for nobody while it holds others.
     */
    @Scheduled(cron = "${quest-engine.plan-cache.cleanup-cron}", zone = "UTC")
    @SchedulerLock(name = "plan-cache-cleanup", lockAtLeastFor = "PT1M")
    public void removeExpired() {
        int removed = jdbc.sql("DELETE FROM plan_cache WHERE id IN "
                + "(SELECT id FROM plan_cache WHERE expires_at <= now() FOR UPDATE SKIP LOCKED)").update();
        log.info("Removed {} expired plan cache entries", removed);
    }

    private static Map<String, Object> key(ShareableRequest request, PlanVersions versions) {
        Map<String, Object> key = new HashMap<>();
        key.put("topic", request.topic());
        key.put("level", request.level().name());
        key.put("language", request.language());
        key.put("cost", request.cost().name());
        key.put("model", versions.model());
        key.put("generator", versions.generator());
        key.put("validation", versions.validation());
        key.put("safety", versions.safety());
        return key;
    }

    /** An entry that cannot be read is a miss. The parser's message would repeat the plan, so it is not logged. */
    private Optional<Cached> read(UUID id, String blueprint) {
        try {
            PlanBlueprint plan = json.readValue(blueprint, PlanBlueprint.class);
            if (ShareablePlan.screen(plan).shareable().filter(ok -> plans.isValid(ok.blueprint())).isEmpty()) {
                log.error("Plan cache entry {} no longer passes the checks, so it is not served", id);
                return Optional.empty();
            }
            return Optional.of(new Cached(id, plan));
        } catch (JsonProcessingException ex) {
            log.error("Plan cache entry {} cannot be read", id);
            return Optional.empty();
        }
    }

    private String write(PlanBlueprint blueprint) {
        try {
            return json.writeValueAsString(blueprint);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("A plan cannot be written as JSON");
        }
    }
}
