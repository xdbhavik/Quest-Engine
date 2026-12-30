package com.questengine.planning;

import static com.questengine.planning.Plans.plan;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;

/** Opting out, and what deleting an account must do, also at the same moment as other work (task 2.2.9). */
class CacheRemovalIT extends SharedPlansTest {

    private static final PlanRequest GO = rust("Learn Go");

    @TempDir
    private static Path folder;

    @Autowired
    private CacheSharing choice;
    @Autowired
    private PlanSharing sharing;
    @Autowired
    private ReadyPlans ready;

    @DynamicPropertySource
    static void policy(DynamicPropertyRegistry registry) {
        registry.add("quest-engine.policy.location", () -> approvedPolicy(folder));
    }

    @Test
    void optingOutRemovesTheUsersEntriesAndLeavesCopiesAndOtherUsersEntries() throws Exception {
        ApiClient ann = optedIn("ann");
        optedIn("bob");
        publish(job("ann"), plan(), approved(plan()));
        sharing.on(new PlanGenerated(job("bob"), Plans.shareable(GO), VERSIONS, plan(), approved(plan())));
        UUID annsEntry = jdbc.sql("SELECT entry_id FROM cache_contributions WHERE user_id = ?").param(idOf("ann"))
                .query(UUID.class).single();
        ApiClient cat = signIn("cat", ACCEPTED);
        ReadyPlan.Copy copy = (ReadyPlan.Copy) find("cat", RUST);
        JsonNode before = ApiClient.body(cat.get("/api/roadmaps/" + copy.roadmapId()));

        assertThat(share(ann, false)).isEqualTo(204);

        assertThat(ApiClient.body(ann.get("/api/me")).get("cacheSharing").asBoolean()).isFalse();
        assertThat(find("cat", RUST)).isEqualTo(new ReadyPlan.None());
        assertThat(find("cat", GO)).isInstanceOf(ReadyPlan.Copy.class);
        assertThat(ApiClient.body(cat.get("/api/roadmaps/" + copy.roadmapId()))).isEqualTo(before);
        assertThat(jdbc.sql("SELECT user_id FROM cache_contributions").query(UUID.class).single())
                .isEqualTo(idOf("bob"));
        assertThat(jdbc.sql("SELECT kind || ' ' || coalesce(reason, '-') FROM cache_events WHERE entry_id = ? "
                + "ORDER BY created_at").param(annsEntry).query(String.class).list())
                .containsExactly("SHARED -", "SERVED -", "WITHDRAWN OPTED_OUT");

        assertThat(share(ann, false)).as("again").isEqualTo(204);
        assertThat(events("WITHDRAWN")).isEqualTo(1);
    }

    /** Leaving must not make room for a plan that was taken down. */
    @ParameterizedTest
    @EnumSource(value = CacheEvents.Reason.class, names = {"OPTED_OUT", "ACCOUNT_DELETED"})
    void whatWasReportedOrWithdrawnStaysBlockedWithoutItsPlanAndItsUser(CacheEvents.Reason reason) throws Exception {
        optedIn("ann");
        optedIn("bob");
        for (String topic : List.of("Learn Rust", "Learn Go", "Learn Zig", "Learn Java")) {
            shareAs("ann", topic);
        }
        jdbc.sql("UPDATE plan_cache SET state = 'REPORTED' WHERE topic = 'learn rust'").update();
        jdbc.sql("UPDATE plan_cache SET state = 'WITHDRAWN', blueprint = NULL WHERE topic = 'learn go'").update();
        jdbc.sql("UPDATE plan_cache SET expires_at = now() WHERE topic = 'learn zig'").update();
        String expiry = "SELECT expires_at FROM plan_cache WHERE topic = 'learn rust'";
        Object before = jdbc.sql(expiry).query().singleValue();
        UUID ann = idOf("ann");

        transaction.executeWithoutResult(status -> {
            if (reason == CacheEvents.Reason.OPTED_OUT) {
                choice.optOut(ann);
            } else {
                choice.forget(ann);
            }
        });

        assertThat(jdbc.sql("SELECT topic || ' ' || state FROM plan_cache ORDER BY topic").query(String.class).list())
                .containsExactly("learn go WITHDRAWN", "learn rust WITHDRAWN");
        assertThat(count("plan_cache WHERE blueprint IS NOT NULL")).isZero();
        assertThat(count("cache_contributions")).isZero();
        assertThat(jdbc.sql("SELECT reason FROM cache_events WHERE kind = 'WITHDRAWN'").query(String.class).list())
                .as("the one that was withdrawn before is not logged again").containsOnly(reason.name()).hasSize(3);
        assertThat(jdbc.sql(expiry).query().singleValue()).isEqualTo(before);

        for (String topic : List.of("Learn Rust", "Learn Go", "Learn Java")) {
            shareAs("bob", topic);
        }
        assertThat(find("bob", RUST)).isEqualTo(new ReadyPlan.None());
        assertThat(find("bob", GO)).isEqualTo(new ReadyPlan.None());
        assertThat(find("bob", rust("Learn Java"))).as("nothing was wrong with it").isInstanceOf(ReadyPlan.Copy.class);
        assertThat(count("cache_contributions")).isEqualTo(1);

        jdbc.sql("UPDATE plan_cache SET expires_at = now() WHERE topic = 'learn rust'").update();
        shareAs("bob", "Learn Rust");
        assertThat(find("bob", RUST)).as("after it expired").isInstanceOf(ReadyPlan.Copy.class);
    }

    /** The account can go, because nothing that stays refers to it. */
    @Test
    void anAccountWhoseEntryWasReportedCanBeDeleted() throws Exception {
        optedIn("ann");
        shareAs("ann", "Learn Rust");
        jdbc.sql("UPDATE plan_cache SET state = 'REPORTED'").update();
        UUID ann = idOf("ann");

        transaction.executeWithoutResult(status -> {
            choice.forget(ann);
            jdbc.sql("DELETE FROM generation_jobs WHERE user_id = ?").param(ann).update();
            jdbc.sql("DELETE FROM ai_allowances WHERE user_id = ?").param(ann).update();
            assertThat(jdbc.sql("DELETE FROM users WHERE id = ?").param(ann).update()).isEqualTo(1);
        });

        assertThat(count("plan_cache WHERE state = 'WITHDRAWN'")).isEqualTo(1);
    }

    @Test
    void aRequestInFlightSharesNothingAfterAnOptOutEvenIfSharingIsTurnedOnAgain() throws Exception {
        ApiClient ann = optedIn("ann");
        UUID job = job("ann");
        share(ann, false);

        publish(job, plan(), approved(plan()));
        assertThat(count("plan_cache")).isZero();

        share(ann, true);
        publish(job, plan(), approved(plan()));
        assertThat(count("plan_cache")).isZero();

        publish(job("ann"), plan(), approved(plan()));
        assertThat(count("plan_cache")).isEqualTo(1);
    }

    @Test
    void anOptOutThatFailsHalfwayChangesNothing() throws Exception {
        ApiClient ann = optedIn("ann");
        publish(job("ann"), plan(), approved(plan()));
        jdbc.sql("ALTER TABLE cache_events ADD CONSTRAINT test_refuses CHECK (kind <> 'WITHDRAWN')").update();
        try {
            assertThat(share(ann, false)).isEqualTo(500);
        } finally {
            jdbc.sql("ALTER TABLE cache_events DROP CONSTRAINT test_refuses").update();
        }

        assertThat(count("plan_cache")).isEqualTo(1);
        assertThat(ApiClient.body(ann.get("/api/me")).get("cacheSharing").asBoolean()).isTrue();
    }

    @Test
    void aPlanSharedWhileAnOptOutIsUnderWayIsNotStored() throws Exception {
        optedIn("ann");
        UUID ann = idOf("ann");
        UUID job = job("ann");
        CompletableFuture<Void> store = new CompletableFuture<>();

        transaction.executeWithoutResult(status -> {
            choice.optOut(ann);
            store.completeAsync(() -> {
                sharing.on(event(job, plan(), approved(plan())));
                return null;
            });
            blocked();
        });
        store.get(20, TimeUnit.SECONDS);

        assertThat(count("plan_cache")).isZero();
        assertThat(count("cache_events")).isZero();
    }

    @Test
    void anOptOutDuringAStoreWaitsAndThenRemovesTheEntry() throws Exception {
        optedIn("ann");
        UUID ann = idOf("ann");
        UUID job = job("ann");
        CompletableFuture<Void> store = new CompletableFuture<>();
        CompletableFuture<Void> optOut = new CompletableFuture<>();

        transaction.executeWithoutResult(status -> {
            // Holds the key, so that the store stops midway, with the user row locked.
            cache.add(Plans.shareable(RUST), VERSIONS, Plans.shareable(plan()));
            store.completeAsync(() -> {
                sharing.on(event(job, plan(), approved(plan())));
                return null;
            });
            blocked(1);
            optOut.completeAsync(() -> {
                choice.optOut(ann);
                return null;
            });
            blocked(2);
            status.setRollbackOnly();
        });
        store.get(20, TimeUnit.SECONDS);
        optOut.get(20, TimeUnit.SECONDS);

        assertThat(count("plan_cache")).isZero();
        assertThat(events("SHARED")).as("it was stored first").isEqualTo(1);
        assertThat(events("WITHDRAWN")).isEqualTo(1);
    }

    @Test
    void anOptOutWaitsForACopyBeingMadeWhichThenStays() throws Exception {
        optedIn("ann");
        publish(job("ann"), plan(), approved(plan()));
        UUID ann = idOf("ann");
        UUID bob = Jobs.user(jdbc, "bob");
        CompletableFuture<Void> optOut = new CompletableFuture<>();

        transaction.executeWithoutResult(status -> {
            assertThat(ready.find(bob, RUST, false, false, () -> VERSIONS)).isInstanceOf(ReadyPlan.Copy.class);
            optOut.completeAsync(() -> {
                choice.optOut(ann);
                return null;
            });
            blocked();
            assertThat(optOut).isNotDone();
        });
        optOut.get(20, TimeUnit.SECONDS);

        assertThat(count("roadmaps")).isEqualTo(1);
        assertThat(count("plan_cache")).isZero();
        assertThat(ready.find(bob, RUST, false, false, () -> VERSIONS)).isEqualTo(new ReadyPlan.None());
    }

    @Test
    void aRequestDuringAnOptOutWaitsAndThenMisses() throws Exception {
        optedIn("ann");
        publish(job("ann"), plan(), approved(plan()));
        UUID ann = idOf("ann");
        UUID bob = Jobs.user(jdbc, "bob");
        CompletableFuture<ReadyPlan> answer = new CompletableFuture<>();

        transaction.executeWithoutResult(status -> {
            choice.optOut(ann);
            answer.completeAsync(() -> ready.find(bob, RUST, false, false, () -> VERSIONS));
            blocked();
        });

        assertThat(answer.get(20, TimeUnit.SECONDS)).isEqualTo(new ReadyPlan.None());
        assertThat(count("roadmaps")).isZero();
    }

    /** Whatever the order they happen to run in, nothing of the user is left and nobody waits for ever. */
    @RepeatedTest(15)
    void optingOutStoringServingAndCleaningUpAtOnceLeaveNothingShared() throws Exception {
        optedIn("ann");
        UUID ann = idOf("ann");
        UUID bob = Jobs.user(jdbc, "bob");
        sharing.on(new PlanGenerated(job("ann"), Plans.shareable(GO), VERSIONS, plan(), approved(plan())));
        jdbc.sql("UPDATE plan_cache SET expires_at = now()").update();
        UUID job = job("ann");
        CyclicBarrier start = new CyclicBarrier(4);
        List<Callable<Object>> work = List.of(
                () -> {
                    start.await();
                    choice.optOut(ann);
                    return "";
                },
                () -> {
                    start.await();
                    sharing.on(event(job, plan(), approved(plan())));
                    return "";
                },
                () -> {
                    start.await();
                    return ready.find(bob, RUST, false, false, () -> VERSIONS);
                },
                () -> {
                    start.await();
                    cache.removeExpired();
                    return "";
                });
        try (var executor = Executors.newFixedThreadPool(4)) {
            for (Future<Object> done : executor.invokeAll(work, 30, TimeUnit.SECONDS)) {
                done.get();
            }
        }

        assertThat(count("plan_cache")).isZero();
        assertThat(count("cache_contributions")).isZero();
        assertThat(events("SERVED")).isEqualTo(count("roadmaps"));
    }

    @Test
    void theCleanUpSkipsAnEntryThatIsLocked() throws Exception {
        UUID entry = entry();
        jdbc.sql("UPDATE plan_cache SET expires_at = now()").update();
        transaction.executeWithoutResult(status -> {
            jdbc.sql("SELECT id FROM plan_cache WHERE id = ? FOR UPDATE").param(entry).query(UUID.class).single();
            assertThat(CompletableFuture.runAsync(cache::removeExpired)).succeedsWithin(10, TimeUnit.SECONDS);
        });
        assertThat(count("plan_cache")).isEqualTo(1);

        cleanUpMayRunAgain();
        cache.removeExpired();

        assertThat(count("plan_cache")).isZero();
    }

    @Test
    void deletingAnAccountLeavesNoEntryAndNoLinkButKeepsOthersCopies() throws Exception {
        optedIn("ann");
        publish(job("ann"), plan(), approved(plan()));
        UUID ann = idOf("ann");
        UUID bob = Jobs.user(jdbc, "bob");
        ready.find(ann, RUST, false, false, () -> VERSIONS);
        ReadyPlan.Copy bobs = (ReadyPlan.Copy) ready.find(bob, RUST, false, false, () -> VERSIONS);
        UUID inFlight = job("ann");

        transaction.executeWithoutResult(status -> choice.forget(ann));

        assertThat(count("plan_cache")).isZero();
        assertThat(count("cache_contributions")).isZero();
        assertThat(jdbc.sql("SELECT reason FROM cache_events WHERE kind = 'WITHDRAWN'").query(String.class).single())
                .isEqualTo("ACCOUNT_DELETED");
        assertThat(jdbc.sql("SELECT roadmap_id FROM cache_events WHERE roadmap_id IS NOT NULL")
                .query(UUID.class).list()).as("only bob's copy is still named").containsExactly(bobs.roadmapId());
        assertThat(events("SERVED")).as("the events stay").isEqualTo(2);
        assertThat(ready.find(bob, RUST, false, false, () -> VERSIONS)).isEqualTo(new ReadyPlan.None());

        publish(inFlight, plan(), approved(plan()));
        assertThat(count("plan_cache")).isZero();

        // The rest of what package 4.7 will delete.
        jdbc.sql("DELETE FROM generation_jobs WHERE user_id = ?").param(ann).update();
        jdbc.sql("DELETE FROM ai_allowances WHERE user_id = ?").param(ann).update();
        jdbc.sql("UPDATE roadmaps SET latest_version_id = NULL WHERE owner_id = ?").param(ann).update();
        String versions = "(SELECT v.id FROM roadmap_versions v JOIN roadmaps r ON r.id = v.roadmap_id "
                + "WHERE r.owner_id = ?)";
        for (String table : List.of("node_checklist_items", "node_resources")) {
            jdbc.sql("DELETE FROM " + table + " WHERE node_id IN (SELECT id FROM nodes WHERE version_id IN "
                    + versions + ")").param(ann).update();
        }
        for (String part : List.of("edges WHERE version_id", "nodes WHERE version_id", "roadmap_versions WHERE id")) {
            jdbc.sql("DELETE FROM " + part + " IN " + versions).param(ann).update();
        }
        jdbc.sql("DELETE FROM roadmaps WHERE owner_id = ?").param(ann).update();
        assertThat(jdbc.sql("DELETE FROM users WHERE id = ?").param(ann).update()).isEqualTo(1);
        publish(inFlight, plan(), approved(plan()));
        assertThat(count("plan_cache")).isZero();
        assertThat(count("roadmaps")).isEqualTo(1);
        assertThat(count("policy_acceptances WHERE user_id = '" + ann + "'")).isZero();
    }

    @Test
    void anAccountCannotBeDeletedWhileItsEntriesAreShared() throws Exception {
        optedIn("ann");
        publish(job("ann"), plan(), approved(plan()));
        jdbc.sql("DELETE FROM generation_jobs").update();
        jdbc.sql("DELETE FROM ai_allowances").update();

        assertThatThrownBy(() -> jdbc.sql("DELETE FROM users WHERE username = 'ann'").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("cache_contributions_user_fk");
        assertThatThrownBy(() -> choice.forget(idOf("ann")))
                .as("it belongs in the transaction that deletes the account")
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    /** Otherwise the scheduler lock, held for a minute at least, would skip a second run. */
    @BeforeEach
    void cleanUpMayRunAgain() {
        jdbc.sql("UPDATE shedlock SET lock_until = timezone('utc', now())").update();
    }

    private void shareAs(String username, String topic) {
        sharing.on(new PlanGenerated(job(username), Plans.shareable(rust(topic)), VERSIONS, plan(), approved(plan())));
    }

    private ReadyPlan find(String username, PlanRequest request) {
        return ready.find(idOf(username), request, false, false, () -> VERSIONS);
    }
}
