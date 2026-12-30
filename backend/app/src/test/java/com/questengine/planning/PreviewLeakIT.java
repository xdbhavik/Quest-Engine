package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.ApiClient;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/**
 * What a user asks for, their key and an undecided plan reach nobody else and no log, even with logging at its most
 * talkative and with requests that are refused (tasks 2.6.1 to 2.6.4).
 */
@TestPropertySource(properties = {"quest-engine.jobs.poll=50ms", "quest-engine.jobs.retry-delays=1ms,1ms",
        "quest-engine.rate-limits.generation.per-user.requests=100",
        "quest-engine.rate-limits.generation.per-ip.requests=1000"})
@AutoConfigureObservability(tracing = false)
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
class PreviewLeakIT extends ReviewedJobs {

    private static final String TOPIC = "topicmarker5b1f";
    private static final String WISHES = "wishmarker8d3a";
    private static final String KEY = "keymarker2f7c";
    private static final String PLAN = "planmarker6e9d";
    private static final List<String> ALL = List.of(TOPIC, WISHES, KEY, PLAN);

    @LocalManagementPort
    private int managementPort;
    @Autowired
    private LoggingSystem logging;
    private ApiClient bob;
    private ApiClient eve;
    private final List<String> refusals = new ArrayList<>();
    private final List<String> eves = new ArrayList<>();

    @Test
    void askingAcceptingAndRejectingLeaveNothingInALogAMetricOrAnotherUsersAnswer(CapturedOutput output)
            throws Exception {
        bob = signIn("bob");
        eve = signIn("eve");
        saveKey(id("bob"), KEY);
        model.will(Findings.replies(Findings.CLEAR, marked().toString(), Findings.CLEAR));
        for (String logger : List.of(LoggingSystem.ROOT_LOGGER_NAME, "org.springframework", "com.questengine")) {
            logging.setLogLevel(logger, LogLevel.TRACE);
        }
        String kept;
        try {
            refused();
            decide(ask(Map.of()), "reject", Map.of());
            decide(ask(Map.of("keySource", "OWN", "model", "anthropic/test-model")), "reject", Map.of());
            // Nothing of a plan is left once it was rejected, and what was asked for only with the job.
            assertTablesHide(PLAN, List.of());
            assertTablesHide(TOPIC, List.of("generation_jobs"));
            assertTablesHide(WISHES, List.of("generation_jobs"));
            kept = decide(ask(Map.of()), "accept", Map.of("dailyMinutes", 30));
        } finally {
            logging.setLogLevel("com.questengine", null);
            logging.setLogLevel("org.springframework", null);
            logging.setLogLevel(LoggingSystem.ROOT_LOGGER_NAME, LogLevel.INFO);
        }

        // All of them were really there, and the logs were really talkative.
        assertThat(model.keys()).contains(KEY);
        assertThat(model.calls()).anySatisfy(call -> assertThat(call.user()).contains(TOPIC, WISHES));
        assertThat(kept).contains(TOPIC, PLAN);
        assertThat(output.getAll()).contains("\"DEBUG\"", "\"TRACE\"", "/api/roadmaps/generate", "/accept",
                "/reject", "/preview");
        assertHidden("a log", output.getAll());
        assertThat(refusals).hasSize(10).allSatisfy(answer -> assertHidden("a refusal", answer));
        assertThat(eves).hasSize(27).allSatisfy(answer -> assertHidden("an answer to someone else", answer));
        String metrics = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + managementPort + "/actuator/prometheus")).build(),
                HttpResponse.BodyHandlers.ofString()).body();
        assertThat(metrics).contains("quest_engine_plan_preview_time_seconds_bucket",
                "quest_engine_plan_preview_decisions_total");
        assertHidden("a metric", metrics);
        assertTablesHide(KEY, List.of());
    }

    /** Bodies that hold the words, each refused at another point. */
    private void refused() throws Exception {
        for (Map<String, Object> wrong : List.<Map<String, Object>>of(Map.of("topic", (TOPIC + " ").repeat(9)),
                Map.of("wishes", (WISHES + " ").repeat(50)), Map.of("language", TOPIC), Map.of("model", TOPIC + "!"),
                Map.of("level", TOPIC), Map.of(TOPIC, WISHES), Map.of("targetDate", TOPIC),
                Map.of("dailyMinutes", 0))) {
            Map<String, Object> body = body(wrong);
            HttpResponse<String> response = bob.post("/api/roadmaps/generate", body);
            assertThat(response.statusCode()).as(wrong.keySet().toString()).isEqualTo(400);
            refusals.add(response.body());
        }
        HttpResponse<String> cut = bob.post("/api/roadmaps/generate", "{\"topic\":\"" + TOPIC + "\",\"wishes\":" + WISHES);
        assertError(cut, 400, "MALFORMED_JSON");
        refusals.add(cut.body());
        HttpResponse<String> model = bob.post("/api/roadmaps/generate", body(Map.of("model", "anthropic/other")));
        assertError(model, 400, "MODEL_NOT_SUPPORTED");
        refusals.add(model.body());
        assertThat(count("generation_jobs")).isZero();
    }

    private UUID ask(Map<String, Object> more) throws Exception {
        HttpResponse<String> response = bob.post("/api/roadmaps/generate", body(more));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        UUID job = UUID.fromString(ApiClient.body(response).get("jobId").asText());
        Await.until("the job to end", () -> store.find(job).orElseThrow().status().isFinished());
        assertThat(job(job)).containsEntry("preview_state", "OPEN");
        return job;
    }

    /** Eve tries everything before and after. Returns what the owner saw. */
    private String decide(UUID job, String decision, Map<String, Object> body) throws Exception {
        String seen = bob.get("/api/jobs/" + job + "/preview").body();
        String roadmap = ApiClient.body(bob.get("/api/jobs/" + job + "/preview")).get("roadmapId").asText();
        assertThat(seen).contains(PLAN);
        eveTries(job, roadmap);
        assertThat(bob.post("/api/jobs/" + job + "/" + decision, body).statusCode()).isBetween(201, 204);
        assertHidden("the job", bob.get("/api/jobs/" + job).body());
        eves.add(eve.get("/api/jobs/" + job + "/preview").body());
        eves.add(eve.get("/api/roadmaps/" + roadmap).body());
        eves.add(eve.get("/api/enrollments").body());
        return seen;
    }

    private void eveTries(UUID job, String roadmap) throws Exception {
        for (HttpResponse<String> answer : List.of(eve.get("/api/jobs/" + job), eve.get("/api/jobs/" + job + "/preview"),
                eve.post("/api/jobs/" + job + "/accept", Map.of()), eve.post("/api/jobs/" + job + "/reject", null),
                eve.get("/api/roadmaps/" + roadmap))) {
            assertError(answer, 404, "NOT_FOUND");
            eves.add(answer.body());
        }
        eves.add(eve.get("/api/roadmaps").body());
    }

    private static Map<String, Object> body(Map<String, Object> more) {
        Map<String, Object> body = new HashMap<>(Map.of("requestKey", UUID.randomUUID().toString(), "topic",
                "Learn " + TOPIC, "level", "BEGINNER", "cost", "FREE_ONLY", "language", "en", "wishes",
                "Only " + WISHES, "keySource", "OURS"));
        body.putAll(more);
        return body;
    }

    private static ObjectNode marked() {
        ObjectNode draft = Drafts.valid();
        for (int i = 0; i < draft.get("nodes").size(); i++) {
            Drafts.node(draft, i).put("title", PLAN + " title " + i).put("description", PLAN + " description");
            Drafts.item(draft, i).put("label", PLAN + " item");
            Drafts.resource(draft, i).put("title", PLAN + " resource");
        }
        return draft;
    }

    private void assertTablesHide(String marker, List<String> except) {
        List<String> tables = jdbc.sql("SELECT quote_ident(tablename) FROM pg_tables WHERE schemaname = 'public'")
                .query(String.class).list();
        assertThat(tables).contains("generation_jobs", "ai_usage", "plan_cache", "roadmaps", "nodes");
        for (String table : tables) {
            boolean found = jdbc.sql("SELECT coalesce(string_agg(t::text, ' '), '') FROM " + table + " t")
                    .query(String.class).single().contains(marker);
            assertThat(found).as("%s holds %s", table, marker).isEqualTo(except.contains(table));
        }
    }

    private static void assertHidden(String where, String text) {
        for (String marker : ALL) {
            assertThat(text.toLowerCase(Locale.ROOT).contains(marker)).as("%s holds %s", where, marker).isFalse();
        }
    }
}
