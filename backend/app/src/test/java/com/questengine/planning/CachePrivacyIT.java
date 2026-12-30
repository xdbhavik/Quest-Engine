package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static com.questengine.planning.Plans.node;
import static com.questengine.planning.Plans.plan;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.StartingLevel;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/**
 * The whole life of shared plans, looked at from outside: what the event log, the entries, the answers and the
 * application log hold afterwards (task 2.2.12).
 */
@Import(FakeHandler.Beans.class)
@TestPropertySource(properties = "quest-engine.jobs.poll=50ms")
class CachePrivacyIT extends SharedPlansTest {

    private static final String TOPIC = "Learn Blorptastic Rust";
    private static final PlanRequest REQUEST = rust(TOPIC);
    private static final String STEP = "Forge a quuxish game";
    private static final PlanBlueprint PLAN = plan(node("a-game", STEP, "Do it.", "Try it", Plans.RESOURCE));
    private static final String GOAL = "my goal is to impress grandpa zebedee";

    @TempDir
    private static Path folder;

    @Autowired
    private ReadyPlans ready;
    @Autowired
    private JobService jobs;
    @Autowired
    private FakeHandler handler;
    @Autowired
    private CacheSharing choice;

    @DynamicPropertySource
    static void policy(DynamicPropertyRegistry registry) {
        registry.add("quest-engine.policy.location", () -> approvedPolicy(folder));
    }

    @BeforeEach
    void idle() {
        handler.reset();
    }

    @Test
    void eachEventIsLoggedOnceAndNoLogHoldsTextOrPeople(CapturedOutput output) throws Exception {
        ApiClient ann = optedIn("annabel");
        ApiClient bob = signIn("bobbert", ACCEPTED);

        // A miss, for a request with words of its own, then one that is generated and shared.
        assertThat(ready.find(idOf("annabel"), new PlanRequest(TOPIC, StartingLevel.BEGINNER, "en", PlanCost.ANY,
                GOAL), false, VERSIONS)).isEqualTo(new ReadyPlan.None());
        assertThat(ready.find(idOf("annabel"), REQUEST, false, VERSIONS)).isEqualTo(new ReadyPlan.None());
        UUID job = generate("annabel");
        Await.until("the plan to be shared", () -> count("plan_cache") == 1);
        UUID entry = jdbc.sql("SELECT id FROM plan_cache").query(UUID.class).single();
        UUID copy = shown(((ReadyPlan.Copy) ready.find(idOf("bobbert"), REQUEST, false, VERSIONS)).roadmapId());
        String seen = bob.get("/api/roadmaps/" + copy).body() + bob.get("/api/roadmaps").body()
                + bob.get("/api/me").body();
        String path = "/api/roadmaps/" + copy + "/cache-report";
        seen += bob.post(path, null).body() + bob.post(path, null).body();
        String entries = rows("plan_cache");
        assertThat(share(ann, false)).isEqualTo(204);
        assertThat(share(ann, false)).isEqualTo(204);

        assertThat(jdbc.sql("SELECT kind || ' ' || coalesce(reason, '-') FROM cache_events WHERE entry_id = ? "
                + "ORDER BY created_at").param(entry).query(String.class).list())
                .containsExactly("SHARED -", "SERVED -", "REPORTED -", "WITHDRAWN OPTED_OUT");
        assertThat(count("cache_events WHERE created_at > now() - interval '1 minute' AND model = 'model-1' "
                + "AND generator_version = 'gen-1' AND validation_version = 'val-1' AND safety_version = 'safe-1'"))
                .isEqualTo(4).isEqualTo(count("cache_events"));

        String events = rows("cache_events");
        String log = output.getAll();
        assertThat(entries).as("the rows are read").contains("learn blorptastic rust", STEP);
        assertThat(log).as("the log is read").contains("Request completed", "Plan cache entry " + entry);
        for (String text : List.of("blorptastic", "quuxish", "zebedee", "grandpa")) {
            assertThat(events).doesNotContainIgnoringCase(text);
            assertThat(log).doesNotContainIgnoringCase(text);
        }
        for (String trace : List.of("annabel", idOf("annabel").toString(), job.toString())) {
            assertThat(seen).as("what bobbert is told").doesNotContain(trace);
            assertThat(entries).doesNotContain(trace);
            assertThat(events).doesNotContain(trace);
        }
        assertThat(seen).as("nor which entry it was").doesNotContain(entry.toString());
        for (String trace : List.of("bobbert", idOf("bobbert").toString())) {
            assertThat(entries).doesNotContain(trace);
            assertThat(events).doesNotContain(trace);
        }
        assertThat(entries).as("nor whose copy there is").doesNotContain(copy.toString());
        assertThat(log).doesNotContain("annabel", "bobbert");
        assertThat(rows("plan_cache")).as("the marker that is left").doesNotContain(STEP);
        assertThat(count("cache_contributions")).isZero();
    }

    /** A database failure is where a message could repeat the row it was about. */
    @Test
    void failuresOfServingAndReportingLogNoTextEither(CapturedOutput output) throws Exception {
        ApiClient bob = signIn("bobbert", ACCEPTED);
        transaction.executeWithoutResult(status ->
                cache.add(Plans.shareable(REQUEST), VERSIONS, Plans.shareable(PLAN)));
        UUID copy = shown(((ReadyPlan.Copy) ready.find(idOf("bobbert"), REQUEST, false, VERSIONS)).roadmapId());
        jdbc.sql("ALTER TABLE plan_cache ADD CONSTRAINT test_refuses CHECK (state = 'ACTIVE')").update();
        try {
            assertThat(bob.post("/api/roadmaps/" + copy + "/cache-report", null).statusCode()).isEqualTo(500);
        } finally {
            jdbc.sql("ALTER TABLE plan_cache DROP CONSTRAINT test_refuses").update();
        }

        assertThat(output.getAll()).contains("test_refuses");
        assertThat(output.getAll()).doesNotContainIgnoringCase("blorptastic").doesNotContain("quuxish", "bobbert");
        assertThat(events("REPORTED")).isZero();
    }

    /** Whoever may read the log afterwards cannot tell that a deleted account ever had a copy. */
    @Test
    void deletingAnAccountRemovesItsLinksFromTheLog() throws Exception {
        transaction.executeWithoutResult(status ->
                cache.add(Plans.shareable(REQUEST), VERSIONS, Plans.shareable(PLAN)));
        ApiClient bob = signIn("bobbert", ACCEPTED);
        UUID copy = shown(((ReadyPlan.Copy) ready.find(idOf("bobbert"), REQUEST, false, VERSIONS)).roadmapId());
        bob.post("/api/roadmaps/" + copy + "/cache-report", null);
        assertThat(rows("cache_events")).contains(copy.toString());

        transaction.executeWithoutResult(status -> choice.forget(idOf("bobbert")));

        assertThat(rows("cache_events")).doesNotContain(copy.toString());
        assertThat(events("SERVED")).isEqualTo(1);
        assertThat(events("REPORTED")).isEqualTo(1);
    }

    @Test
    void deletingACopyRemovesItsLinksFromTheLogAndNoOthers() throws Exception {
        transaction.executeWithoutResult(status ->
                cache.add(Plans.shareable(REQUEST), VERSIONS, Plans.shareable(PLAN)));
        ApiClient bob = signIn("bobbert", ACCEPTED);
        ApiClient ann = signIn("annabel", ACCEPTED);
        UUID kept = shown(((ReadyPlan.Copy) ready.find(idOf("bobbert"), REQUEST, false, VERSIONS)).roadmapId());
        UUID copy = shown(((ReadyPlan.Copy) ready.find(idOf("bobbert"), REQUEST, false, VERSIONS)).roadmapId());
        assertThat(bob.post("/api/roadmaps/" + copy + "/cache-report", null).statusCode()).isEqualTo(204);

        assertThat(ann.delete("/api/roadmaps/" + copy).statusCode()).isEqualTo(404);
        assertThat(rows("cache_events")).as("nobody else can do it").contains(copy.toString());
        assertThat(bob.delete("/api/roadmaps/" + copy).statusCode()).isEqualTo(204);

        assertThat(rows("cache_events")).doesNotContain(copy.toString()).contains(kept.toString());
        assertThat(events("SERVED")).isEqualTo(2);
        assertThat(events("REPORTED")).isEqualTo(1);
    }

    /** Otherwise a roadmap could be gone with its link left in the log. */
    @Test
    void aCopyIsNotDeletedIfItsLinksCannotBe() throws Exception {
        transaction.executeWithoutResult(status ->
                cache.add(Plans.shareable(REQUEST), VERSIONS, Plans.shareable(PLAN)));
        ApiClient bob = signIn("bobbert", ACCEPTED);
        UUID copy = shown(((ReadyPlan.Copy) ready.find(idOf("bobbert"), REQUEST, false, VERSIONS)).roadmapId());
        jdbc.sql("ALTER TABLE cache_events ADD CONSTRAINT test_refuses CHECK (kind <> 'SERVED' "
                + "OR roadmap_id IS NOT NULL)").update();
        try {
            assertThat(bob.delete("/api/roadmaps/" + copy).statusCode()).isEqualTo(500);
        } finally {
            jdbc.sql("ALTER TABLE cache_events DROP CONSTRAINT test_refuses").update();
        }

        assertThat(bob.get("/api/roadmaps/" + copy).statusCode()).isEqualTo(200);
        assertThat(rows("cache_events")).contains(copy.toString());
    }

    /** Runs a job, whose input holds the user's own words, through the real worker. */
    private UUID generate(String username) {
        handler.will(job -> new JobOutcome.Succeeded(() -> {
            publisher.publishEvent(new PlanGenerated(job.id(), Plans.shareable(REQUEST), VERSIONS, PLAN,
                    approved(PLAN)));
            return null;
        }));
        return jobs.submit(idOf(username), JobKind.GENERATE, input("{\"goal\":\"" + GOAL + "\"}"),
                UUID.randomUUID().toString()).job().id();
    }

    /** Every column of every row, whatever columns there are. */
    private String rows(String table) {
        return jdbc.sql("SELECT to_jsonb(t)::text FROM " + table + " t").query(String.class).list().toString();
    }
}
