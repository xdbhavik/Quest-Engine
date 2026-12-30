package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static com.questengine.ApiClient.body;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/** Rejected and expired previews are gone for good, start nothing and still count (task 2.6.4). */
class PreviewEndIT extends ReviewedJobs {

    private static final AskedSchedule NO_WISHES = new AskedSchedule(null, null);

    @Autowired
    private PreviewCleanup cleanup;
    @Autowired
    private PreviewService previews;
    @Autowired
    private TransactionTemplate transaction;
    @Autowired
    private ReadyPlans ready;
    @Autowired
    private PlanCache cache;
    @Autowired
    private CurrentVersions versions;
    private ApiClient bob;

    @BeforeEach
    void bob() throws Exception {
        bob = signIn("bob");
        freeCleanUp();
        model.will(Findings.replies(Findings.CLEAR, Drafts.valid().toString(), Findings.CLEAR));
    }

    @Test
    void aRejectedPlanIsDeletedAndTheJobKeepsItsAccounts() throws Exception {
        UUID job = preview("bob", NO_WISHES);
        List<String> spent = accounts();

        assertThat(reject(bob, job).statusCode()).isEqualTo(204);

        assertGone(job, "REJECTED");
        assertThat(accounts()).as("no allowance is given back").isEqualTo(spent);
        assertThat(body(bob.get("/api/me/allowance")).get("used").asInt()).isOne();
        Jobs.assertCountersMatchJobs(jdbc);
        assertUnavailable(bob.get("/api/jobs/" + job + "/preview"), "REJECTED");
        assertUnavailable(accept(bob, job), "REJECTED");
        assertThat(reject(bob, job).statusCode()).as("again").isEqualTo(204);
        assertThat(count("enrollments")).isZero();
    }

    @Test
    void aPlanUnderAnOlderSafetyVersionCanStillBeRejected() throws Exception {
        UUID job = preview("bob", NO_WISHES);
        jdbc.sql("UPDATE generation_jobs SET safety_version = 'safety-v0-older'").update();

        assertThat(reject(bob, job).statusCode()).isEqualTo(204);

        assertGone(job, "REJECTED");
    }

    @Test
    void onlyAnUndecidedPlanOfOnesOwnCanBeRejected() throws Exception {
        UUID queued = queue(id("bob"), request("Learn Rust", null));
        assertUnavailable(reject(bob, queued), "NONE");
        attempt();
        ApiClient eve = signIn("eve");
        HttpResponse<String> theirs = reject(eve, queued);
        assertError(theirs, 404, "NOT_FOUND");
        assertThat(reject(eve, UUID.randomUUID()).body()).isEqualTo(theirs.body());
        assertError(eve.send("POST", "/api/jobs/" + queued + "/reject", null, Map.of()), 403, "FORBIDDEN");
        assertThat(accept(bob, queued).statusCode()).isEqualTo(201);

        assertUnavailable(reject(bob, queued), "ACCEPTED");

        assertThat(count("roadmaps")).isOne();
        assertThat(count("enrollments")).isOne();
    }

    @Test
    void anExpiredPlanIsRefusedBeforeItIsDeletedAndAfter() throws Exception {
        UUID late = preview("bob", NO_WISHES);
        expire(late);
        UUID open = preview("bob", NO_WISHES);
        List<String> spent = accounts();

        assertUnavailable(accept(bob, late), "EXPIRED");
        assertThat(count("roadmaps")).as("nothing is deleted yet").isEqualTo(2);
        cleanup.deleteOverdue();

        assertThat(job(late)).containsEntry("preview_state", "EXPIRED").containsEntry("result_version_id", null);
        assertThat(job(open)).containsEntry("preview_state", "OPEN");
        assertThat(count("roadmaps")).isOne();
        assertThat(accounts()).isEqualTo(spent);
        assertUnavailable(accept(bob, late), "EXPIRED");
        assertThat(accept(bob, open).statusCode()).isEqualTo(201);
    }

    @Test
    void rejectingAnExpiredPlanDeletesItAtOnceAsExpired() throws Exception {
        UUID job = preview("bob", NO_WISHES);
        expire(job);

        assertThat(reject(bob, job).statusCode()).isEqualTo(204);

        assertGone(job, "EXPIRED");
        assertThat(reject(bob, job).statusCode()).isEqualTo(204);
    }

    @Test
    void cleaningUpTwiceIsHarmlessAndLeavesAcceptedPlansAlone() throws Exception {
        UUID accepted = preview("bob", NO_WISHES);
        accept(bob, accepted);
        UUID late = preview("bob", NO_WISHES);
        jdbc.sql("UPDATE generation_jobs SET preview_expires_at = now() - interval '1 day'").update();

        cleanup.deleteOverdue();
        Map<String, Object> once = job(late);
        freeCleanUp();
        cleanup.deleteOverdue();

        assertThat(job(late)).isEqualTo(once).containsEntry("preview_state", "EXPIRED");
        assertThat(job(accepted)).containsEntry("preview_state", "ACCEPTED");
        assertThat(count("roadmaps")).isOne();
        assertThat(count("node_progress")).isEqualTo(10);
        assertThat(previews.expire(late)).isFalse();
    }

    @Test
    void onePlanThatCannotBeDeletedHoldsUpNoOther() throws Exception {
        UUID stuck = preview("bob", NO_WISHES);
        UUID late = preview("bob", NO_WISHES);
        expire(stuck);
        expire(late);
        jdbc.sql("ALTER TABLE generation_jobs ADD CONSTRAINT test_refuses CHECK (id <> '" + stuck
                + "' OR preview_state = 'OPEN')").update();
        try {
            cleanup.deleteOverdue();
        } finally {
            jdbc.sql("ALTER TABLE generation_jobs DROP CONSTRAINT test_refuses").update();
        }

        assertThat(job(stuck)).containsEntry("preview_state", "OPEN");
        assertThat(job(late)).containsEntry("preview_state", "EXPIRED");
        assertThat(count("roadmaps")).isOne();
    }

    @RepeatedTest(10)
    void ofAcceptingAndRejectingAtOnceOneWins() throws Exception {
        UUID job = preview("bob", NO_WISHES);
        ApiClient first = again(bob);
        ApiClient second = again(bob);

        List<Integer> statuses = together(List.of(() -> accept(first, job).statusCode(),
                () -> reject(second, job).statusCode()));

        if (statuses.getFirst() == 201) {
            assertThat(statuses).containsExactly(201, 409);
            assertThat(job(job)).containsEntry("preview_state", "ACCEPTED");
            assertThat(count("enrollments")).isOne();
            assertThat(count("nodes")).isEqualTo(10);
        } else {
            assertThat(statuses).containsExactly(409, 204);
            assertGone(job, "REJECTED");
        }
    }

    /** The time is up while the two are on their way. */
    @RepeatedTest(10)
    void ofAcceptingAndCleaningUpAtOnceOneWins() throws Exception {
        UUID job = preview("bob", NO_WISHES);
        ApiClient client = again(bob);
        jdbc.sql("UPDATE generation_jobs SET preview_expires_at = clock_timestamp() + interval '5 milliseconds'")
                .update();

        List<Integer> statuses = together(List.of(() -> accept(client, job).statusCode(), () -> {
            Thread.sleep(5);
            cleanup.deleteOverdue();
            return 0;
        }));

        if (statuses.getFirst() == 201) {
            assertThat(job(job)).containsEntry("preview_state", "ACCEPTED");
            assertThat(count("enrollments")).isOne();
            assertThat(count("nodes")).isEqualTo(10);
        } else {
            assertThat(statuses.getFirst()).isEqualTo(409);
            // The clean-up may have passed over it while the request held it.
            previews.expire(job);
            assertGone(job, "EXPIRED");
        }
    }

    @Test
    void anAcceptanceThatWaitsForTheCleanUpFindsThePlanGone() throws Exception {
        UUID job = preview("bob", NO_WISHES);
        ApiClient client = again(bob);
        CompletableFuture<HttpResponse<String>> answer = new CompletableFuture<>();

        transaction.executeWithoutResult(status -> {
            expire(job);
            assertThat(previews.expire(job)).isTrue();
            answer.completeAsync(() -> {
                try {
                    return accept(client, job);
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            });
            waiting();
        });

        assertUnavailable(answer.get(20, TimeUnit.SECONDS), "EXPIRED");
        assertThat(count("enrollments")).isZero();
    }

    @Test
    void theCleanUpPassesOverAPlanThatIsJustBeingDecided() throws Exception {
        UUID job = preview("bob", NO_WISHES);
        expire(job);

        transaction.executeWithoutResult(status -> {
            assertThat(store.lock(job)).isPresent();
            CompletableFuture.runAsync(cleanup::deleteOverdue).orTimeout(20, TimeUnit.SECONDS).join();
        });

        assertThat(job(job)).containsEntry("preview_state", "OPEN");
    }

    /** The log says that a plan was served, which is still true, but not to which roadmap. */
    @Test
    void aCopyOfASharedPlanLeavesItsEntryAndItsLogBehind() throws Exception {
        PlanRequest shared = Plans.request("Learn Rust");
        PlanVersions now = versions.of("anthropic/test-model").orElseThrow();
        transaction.executeWithoutResult(status -> cache.add(Plans.shareable(shared), now,
                Plans.shareable(Plans.plan())));
        ReadyPlan.Copy copy = (ReadyPlan.Copy) ready.find(id("bob"), shared, false, false, () -> now);
        UUID job = jdbc.sql("INSERT INTO generation_jobs (user_id, model, key_source, attempt_cost_max, kind, status, "
                        + "input_json, client_request_key, deadline_at, result_version_id, safety_version, "
                        + "plan_source, preview_state, preview_at, preview_expires_at) VALUES (?, 'm', 'OURS', 0, 'GENERATE', "
                        + "'SUCCEEDED', '{}', 'k', now(), ?, ?, 'CACHED', 'OPEN', now(), now() + interval '1 day') "
                        + "RETURNING id")
                .params(id("bob"), copy.versionId(), now.safety()).query(UUID.class).single();
        assertThat(count("cache_events WHERE kind = 'SERVED' AND roadmap_id IS NOT NULL")).isOne();

        assertThat(reject(bob, job).statusCode()).isEqualTo(204);

        assertGone(job, "REJECTED");
        assertThat(count("plan_cache WHERE state = 'ACTIVE'")).as("others still get it").isOne();
        assertThat(count("cache_events WHERE kind = 'SERVED' AND roadmap_id IS NULL")).isOne();
    }

    /** As if a minute had passed since the last run. */
    private void freeCleanUp() {
        jdbc.sql("UPDATE shedlock SET lock_until = now() AT TIME ZONE 'UTC' WHERE name = 'preview-cleanup'").update();
    }

    private void expire(UUID job) {
        jdbc.sql("UPDATE generation_jobs SET preview_expires_at = now() WHERE id = ?").param(job).update();
    }

    private void waiting() {
        try {
            Await.until("a statement to wait for a lock", () -> jdbc.sql(
                    "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'")
                    .query(Integer.class).single() >= 1);
        } catch (InterruptedException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private void assertGone(UUID job, String state) {
        assertThat(job(job)).containsEntry("status", "SUCCEEDED").containsEntry("preview_state", state)
                .containsEntry("result_version_id", null).containsEntry("enrollment_id", null);
        assertThat(job(job).get("preview_decided_at")).isNotNull();
        for (String table : List.of("roadmaps", "roadmap_versions", "nodes", "edges", "node_checklist_items",
                "node_resources", "enrollments")) {
            assertThat(count(table)).as(table).isZero();
        }
    }

    private List<String> accounts() {
        return jdbc.sql("SELECT to_jsonb(u)::text FROM ai_usage u UNION ALL SELECT to_jsonb(a)::text "
                + "FROM ai_allowances a").query(String.class).list();
    }

    private static void assertUnavailable(HttpResponse<String> response, String state) throws Exception {
        assertThat(assertError(response, 409, "PREVIEW_UNAVAILABLE").at("/details/state").asText()).isEqualTo(state);
    }

    private static HttpResponse<String> accept(ApiClient client, UUID job) throws Exception {
        return client.post("/api/jobs/" + job + "/accept", Map.of());
    }

    private static HttpResponse<String> reject(ApiClient client, UUID job) throws Exception {
        return client.post("/api/jobs/" + job + "/reject", null);
    }
}
