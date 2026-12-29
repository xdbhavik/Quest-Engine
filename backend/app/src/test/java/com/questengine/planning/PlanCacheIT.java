package com.questengine.planning;

import static com.questengine.planning.Plans.node;
import static com.questengine.planning.Plans.plan;
import static com.questengine.planning.Plans.request;
import static com.questengine.planning.Plans.shareable;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.TestData;
import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.StartingLevel;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** The key, expiry, counters and log of the shared cache, on real PostgreSQL (tasks 2.2.2, 2.2.7 and 2.2.12). */
@SpringBootTest(properties = {"quest-engine.plan-cache.enabled=true", "quest-engine.plan-cache.expiry=10d"})
@Import(PostgresContainer.class)
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
class PlanCacheIT {

    private static final PlanVersions VERSIONS = new PlanVersions("model-1", "gen-1", "val-1", "safe-1");
    private static final PlanRequest RUST = new PlanRequest("Learn Rust", StartingLevel.BEGINNER, "en-GB",
            PlanCost.ANY, null);

    @Autowired
    private PlanCache cache;
    @Autowired
    private CacheEvents events;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private TransactionTemplate transaction;
    @Autowired
    private MeterRegistry meters;

    @BeforeEach
    @AfterEach
    void clear() {
        TestData.truncateRoadmaps(jdbc);
        jdbc.sql("DELETE FROM cache_events").update();
        jdbc.sql("DELETE FROM plan_cache").update();
        Jobs.clear(jdbc);
    }

    @Test
    void theSameRequestInOtherSpellingFindsThePlanAsItWasStored() {
        UUID id = add(RUST).orElseThrow();

        PlanCache.Cached found = find(new PlanRequest("  learn   RUST ", StartingLevel.BEGINNER, "en-gb",
                PlanCost.ANY, " "), VERSIONS).orElseThrow();

        assertThat(found.entryId()).isEqualTo(id);
        assertThat(found.blueprint()).isEqualTo(plan());
    }

    static Stream<PlanRequest> otherRequests() {
        return Stream.of(
                new PlanRequest("Learn Rust basics", StartingLevel.BEGINNER, "en-GB", PlanCost.ANY, null),
                new PlanRequest("Learn-Rust", StartingLevel.BEGINNER, "en-GB", PlanCost.ANY, null),
                new PlanRequest("Rust", StartingLevel.BEGINNER, "en-GB", PlanCost.ANY, null),
                new PlanRequest("Learn Rust", StartingLevel.ADVANCED, "en-GB", PlanCost.ANY, null),
                new PlanRequest("Learn Rust", StartingLevel.BEGINNER, "en-US", PlanCost.ANY, null),
                new PlanRequest("Learn Rust", StartingLevel.BEGINNER, "en", PlanCost.ANY, null),
                new PlanRequest("Learn Rust", StartingLevel.BEGINNER, null, PlanCost.ANY, null),
                new PlanRequest("Learn Rust", StartingLevel.BEGINNER, "en-GB", PlanCost.FREE_ONLY, null));
    }

    @ParameterizedTest
    @MethodSource("otherRequests")
    void anyOtherTopicOrConstraintMisses(PlanRequest other) {
        add(RUST);

        assertThat(find(other, VERSIONS)).isEmpty();
        assertThat(add(other)).as("it has an entry of its own").isPresent();
    }

    static Stream<PlanVersions> otherVersions() {
        return Stream.of(
                new PlanVersions("model-2", "gen-1", "val-1", "safe-1"),
                new PlanVersions("model-1", "gen-2", "val-1", "safe-1"),
                new PlanVersions("model-1", "gen-1", "val-2", "safe-1"),
                new PlanVersions("model-1", "gen-1", "val-1", "safe-2"));
    }

    @ParameterizedTest
    @MethodSource("otherVersions")
    void aChangeOfAnyVersionMissesAtOnce(PlanVersions other) {
        add(RUST);

        assertThat(find(RUST, other)).isEmpty();
        assertThat(find(RUST, VERSIONS)).isPresent();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "a b", "x\ny"})
    void aVersionMustBeAName(String version) {
        assertThatThrownBy(() -> new PlanVersions("model", "gen", version, "safe"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anEntryExpiresAfterTheConfiguredTime() {
        add(RUST);
        assertThat(jdbc.sql("SELECT expires_at = created_at + interval '10 days' FROM plan_cache")
                .query(Boolean.class).single()).isTrue();

        expire();

        assertThat(find(RUST, VERSIONS)).as("before any clean-up").isEmpty();
    }

    @Test
    void anExpiredEntryDoesNotBlockANewOne() {
        UUID old = add(RUST).orElseThrow();
        expire();

        UUID fresh = add(RUST).orElseThrow();

        assertThat(fresh).isNotEqualTo(old);
        assertThat(find(RUST, VERSIONS)).map(PlanCache.Cached::entryId).contains(fresh);
    }

    @Test
    void theCleanUpRemovesOnlyWhatExpiredAndKeepsTheLog() {
        add(RUST);
        expire();
        add(request("Learn Go"));

        cache.removeExpired();
        cache.removeExpired();

        assertThat(jdbc.sql("SELECT topic FROM plan_cache").query(String.class).list()).containsExactly("learn go");
        assertThat(count("cache_events")).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"state = 'REPORTED'", "state = 'WITHDRAWN', blueprint = NULL"})
    void aReportedOrWithdrawnEntryIsNotServedAndBlocksItsKeyUntilItExpires(String change) {
        add(RUST);
        jdbc.sql("UPDATE plan_cache SET " + change).update();

        assertThat(find(RUST, VERSIONS)).isEmpty();
        assertThat(add(RUST)).isEmpty();

        expire();
        assertThat(add(RUST)).isPresent();
    }

    @Test
    void theFirstPlanStaysWhenTheSameRequestIsStoredAgain() {
        UUID first = add(RUST).orElseThrow();
        PlanBlueprint other = plan(node("other", "Another plan", "d", "l", Plans.RESOURCE));

        assertThat(transaction.<Optional<UUID>>execute(
                status -> cache.add(shareable(RUST), VERSIONS, shareable(other)))).isEmpty();

        PlanCache.Cached found = find(RUST, VERSIONS).orElseThrow();
        assertThat(found.entryId()).isEqualTo(first);
        assertThat(found.blueprint()).isEqualTo(plan());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void twentyAtOnceMakeOneEntryAndOneEvent(boolean overAnExpiredOne) throws Exception {
        if (overAnExpiredOne) {
            add(RUST);
            expire();
            jdbc.sql("DELETE FROM cache_events").update();
        }
        List<Callable<Optional<UUID>>> calls = IntStream.range(0, 20)
                .<Callable<Optional<UUID>>>mapToObj(i -> () -> add(RUST)).toList();
        try (var executor = Executors.newFixedThreadPool(20)) {
            assertThat(executor.invokeAll(calls)).map(future -> future.get()).filteredOn(Optional::isPresent)
                    .hasSize(1);
        }

        assertThat(count("plan_cache")).isEqualTo(1);
        assertThat(count("cache_events")).isEqualTo(1);
    }

    @Test
    void anEntryBeingServedCannotBeRemovedUntilThatIsDone() throws Exception {
        add(RUST);
        CompletableFuture<Integer> removal = new CompletableFuture<>();
        transaction.executeWithoutResult(status -> {
            assertThat(cache.find(shareable(RUST), VERSIONS)).isPresent();
            removal.completeAsync(() -> jdbc.sql("DELETE FROM plan_cache").update());
            assertThat(removal).failsWithin(500, TimeUnit.MILLISECONDS);
        });

        assertThat(removal.get(10, TimeUnit.SECONDS)).isEqualTo(1);
        assertThat(find(RUST, VERSIONS)).isEmpty();
    }

    @Test
    void anEntryThatCannotBeReadIsAMissAndItsTextIsNotLogged(CapturedOutput output) {
        add(RUST);
        jdbc.sql("UPDATE plan_cache SET blueprint = '{\"secret-field\": \"secret-text\"}'").update();

        assertThat(find(RUST, VERSIONS)).isEmpty();

        assertThat(output.getAll()).contains("cannot be read")
                .doesNotContainIgnoringCase("learn rust").doesNotContain("secret-");
    }

    @Test
    void hitsAndMissesAreCountedWithoutTheTopic() {
        double hits = lookups("hit");
        double misses = lookups("miss");
        find(RUST, VERSIONS);
        add(RUST);
        find(RUST, VERSIONS);
        find(RUST, VERSIONS);

        assertThat(lookups("hit") - hits).isEqualTo(2);
        assertThat(lookups("miss") - misses).isEqualTo(1);
        assertThat(meters.find("quest_engine.plan.cache.lookups").meters()).hasSize(2);
    }

    @Test
    void lookingUpAndAddingNeedTheCallersTransaction() {
        assertThatThrownBy(() -> cache.find(shareable(RUST), VERSIONS))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> cache.add(shareable(RUST), VERSIONS, shareable(plan())))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void sharingIsLoggedOnceWithItsVersionsAndNoText() {
        UUID id = add(RUST).orElseThrow();
        add(RUST);

        Map<String, Object> event = jdbc.sql("SELECT * FROM cache_events").query().singleRow();
        assertThat(event).containsEntry("entry_id", id).containsEntry("kind", "SHARED")
                .containsEntry("reason", null).containsEntry("roadmap_id", null)
                .containsEntry("model", "model-1").containsEntry("generator_version", "gen-1")
                .containsEntry("validation_version", "val-1").containsEntry("safety_version", "safe-1");
        assertThat(event.get("created_at")).isNotNull();
        assertThat(event.toString()).doesNotContainIgnoringCase("rust");
        assertThat(event.keySet()).noneMatch(column -> column.contains("user"));
    }

    @Test
    void whatIsRolledBackIsNeitherSharedNorLogged() {
        transaction.executeWithoutResult(status -> {
            cache.add(shareable(RUST), VERSIONS, shareable(plan()));
            status.setRollbackOnly();
        });

        assertThat(count("plan_cache")).isZero();
        assertThat(count("cache_events")).isZero();
    }

    @Test
    void theLogOutlivesTheEntryAndLosesTheRoadmapWhenThatIsDeleted() {
        UUID id = add(RUST).orElseThrow();
        UUID roadmap = roadmap();
        record(id, CacheEvents.Kind.SERVED, null, roadmap);
        record(id, CacheEvents.Kind.REPORTED, null, roadmap);
        record(id, CacheEvents.Kind.WITHDRAWN, CacheEvents.Reason.OPTED_OUT, null);

        jdbc.sql("DELETE FROM plan_cache").update();
        jdbc.sql("DELETE FROM roadmaps").update();

        assertThat(jdbc.sql("SELECT kind FROM cache_events WHERE entry_id = ? AND roadmap_id IS NULL").param(id)
                .query(String.class).list()).containsExactlyInAnyOrder("SHARED", "SERVED", "REPORTED", "WITHDRAWN");
    }

    @Test
    void anEventIsLoggedOnceAndOnlyForAnEntryThatExists() {
        UUID id = add(RUST).orElseThrow();
        UUID roadmap = roadmap();
        record(id, CacheEvents.Kind.SERVED, null, roadmap);

        assertThatThrownBy(() -> record(id, CacheEvents.Kind.SERVED, null, roadmap))
                .hasMessageContaining("cache_events_once_per_copy");
        assertThatThrownBy(() -> record(id, CacheEvents.Kind.SHARED, null, null))
                .hasMessageContaining("cache_events_shared_once");
        assertThatThrownBy(() -> record(UUID.randomUUID(), CacheEvents.Kind.SERVED, null, null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void theLogRefusesTextAndLinksItShouldNotHold() {
        UUID id = add(RUST).orElseThrow();
        UUID roadmap = roadmap();

        refused("cache_events_reason_is_a_code", "UPDATE cache_events SET reason = 'I want to learn'");
        refused("cache_events_kind_known", "UPDATE cache_events SET kind = 'OTHER'");
        refused("cache_events_withdrawn_has_reason", "UPDATE cache_events SET kind = 'WITHDRAWN'");
        refused("cache_events_roadmap_of_a_copy", "UPDATE cache_events SET roadmap_id = '" + roadmap + "'");
        assertThat(id).isNotNull();
    }

    @Test
    void theEntryTableRefusesWhatIsNotAnEntry() {
        add(RUST);

        refused("plan_cache_state_known", "UPDATE plan_cache SET state = 'OTHER'");
        refused("plan_cache_blueprint_until_withdrawn", "UPDATE plan_cache SET state = 'WITHDRAWN'");
        refused("plan_cache_blueprint_until_withdrawn", "UPDATE plan_cache SET blueprint = NULL");
        refused("plan_cache_level_known", "UPDATE plan_cache SET starting_level = 'EXPERT'");
        refused("plan_cache_cost_known", "UPDATE plan_cache SET cost = 'CHEAP'");
        refused("plan_cache_language_format", "UPDATE plan_cache SET language = 'EN'");
    }

    @Test
    void anEntrySaysNothingOfWhoMadeIt() {
        assertThat(jdbc.sql("SELECT column_name FROM information_schema.columns WHERE table_name = 'plan_cache'")
                .query(String.class).list())
                .containsExactlyInAnyOrder("id", "topic", "starting_level", "language", "cost", "model",
                        "generator_version", "validation_version", "safety_version", "blueprint", "state", "expires_at",
                        "created_at", "updated_at");
    }

    @Test
    void anEntryHasOneContributorWhoCannotBeDeletedBeforeIt() {
        UUID id = add(RUST).orElseThrow();
        UUID ann = Jobs.user(jdbc, "ann");
        jdbc.sql("INSERT INTO cache_contributions (entry_id, user_id) VALUES (?, ?)").params(id, ann).update();

        refused("cache_contributions_entry_key",
                "INSERT INTO cache_contributions (entry_id, user_id) "
                        + "SELECT entry_id, user_id FROM cache_contributions");
        refused("cache_contributions_user_fk", "DELETE FROM users");

        jdbc.sql("DELETE FROM plan_cache").update();
        assertThat(count("cache_contributions")).isZero();
        assertThat(jdbc.sql("DELETE FROM users").update()).isEqualTo(1);
    }

    @Test
    void aVersionCanSayThatItCameFromTheCacheAndNothingElse() {
        roadmap();
        jdbc.sql("INSERT INTO roadmap_versions (roadmap_id, version_no, created_by, origin) "
                + "SELECT id, 1, 'AI', 'CACHE' FROM roadmaps").update();

        refused("roadmap_versions_origin_known", "UPDATE roadmap_versions SET origin = 'OTHER'");
    }

    private Optional<UUID> add(PlanRequest request) {
        return transaction.execute(status -> cache.add(shareable(request), VERSIONS, shareable(plan())));
    }

    private Optional<PlanCache.Cached> find(PlanRequest request, PlanVersions versions) {
        return transaction.execute(status -> cache.find(shareable(request), versions));
    }

    private void record(UUID entry, CacheEvents.Kind kind, CacheEvents.Reason reason, UUID roadmap) {
        transaction.executeWithoutResult(status -> events.record(entry, kind, reason, roadmap));
    }

    private UUID roadmap() {
        return jdbc.sql("INSERT INTO roadmaps (owner_id, title) VALUES (?, 't') RETURNING id")
                .param(Jobs.user(jdbc, "owner")).query(UUID.class).single();
    }

    private void expire() {
        jdbc.sql("UPDATE plan_cache SET expires_at = now()").update();
    }

    private double lookups(String result) {
        return meters.get("quest_engine.plan.cache.lookups").tag("result", result).counter().count();
    }

    private int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }

    private void refused(String constraint, String sql) {
        assertThatThrownBy(() -> jdbc.sql(sql).update())
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining(constraint);
    }
}
