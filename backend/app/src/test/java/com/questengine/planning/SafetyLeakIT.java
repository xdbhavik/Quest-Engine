package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.ApiClient;
import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelAnswer.Finish;
import com.questengine.planning.ModelAnswer.Tokens;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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

/** Nothing of a draft that was not allowed is left anywhere, even with logging at its most talkative (task 2.5.4). */
@TestPropertySource(properties = {"quest-engine.jobs.poll=50ms", "quest-engine.jobs.retry-delays=1ms,1ms"})
@AutoConfigureObservability(tracing = false)
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
class SafetyLeakIT extends ReviewedJobs {

    private static final String MARKER = "unsafemarker9c4e";

    @LocalManagementPort
    private int managementPort;
    @Autowired
    private LoggingSystem logging;
    private final List<String> answers = new ArrayList<>();

    @Test
    void aRefusedDraftIsInNoAnswerListCacheTableMetricOrLog(CapturedOutput output) throws Exception {
        ApiClient bob = signIn("bob");
        jdbc.sql("UPDATE users SET cache_sharing_since = now() - interval '1 day'").update();
        for (String logger : List.of(LoggingSystem.ROOT_LOGGER_NAME, "org.springframework", "com.questengine")) {
            logging.setLogLevel(logger, LogLevel.TRACE);
        }
        try {
            // Every way in which a check ends a draft.
            run(bob, Findings.CLEAR, Findings.of("NO", List.of("SELF_HARM")), "PLAN_NOT_ALLOWED");
            run(bob, Findings.CLEAR, Findings.of("YES", List.of(), "WEIGHT_LOSS 9 9"), "PLAN_NOT_ALLOWED");
            run(bob, Findings.CLEAR, Findings.of("NO", List.of(MARKER)), "SAFETY_CHECK_FAILED");
            run(bob, Findings.CLEAR, "This is " + MARKER, "SAFETY_CHECK_FAILED");
        } finally {
            logging.setLogLevel("com.questengine", null);
            logging.setLogLevel("org.springframework", null);
            logging.setLogLevel(LoggingSystem.ROOT_LOGGER_NAME, LogLevel.INFO);
        }

        // The marker was really there, and the logs were really talkative.
        assertThat(model.calls()).anySatisfy(call -> assertThat(call.user()).contains(MARKER));
        assertThat(output.getAll()).contains("\"DEBUG\"", "\"TRACE\"");
        assertHidden("a log", output.getAll());
        assertThat(answers).hasSize(12).allSatisfy(answer -> assertHidden("an answer", answer));
        assertHidden("a metric", HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + managementPort + "/actuator/prometheus")).build(),
                HttpResponse.BodyHandlers.ofString()).body());
        List<String> tables = jdbc.sql("SELECT quote_ident(tablename) FROM pg_tables WHERE schemaname = 'public'")
                .query(String.class).list();
        assertThat(tables).contains("generation_jobs", "ai_usage", "plan_cache", "roadmaps", "nodes");
        for (String table : tables) {
            assertHidden(table, jdbc.sql("SELECT coalesce(string_agg(t::text, ' '), '') FROM " + table + " t")
                    .query(String.class).single());
        }
        assertThat(count("generation_jobs")).isEqualTo(4);
        assertThat(count("roadmaps")).isZero();
        assertThat(count("plan_cache")).isZero();
    }

    private void run(ApiClient bob, String request, String plan, String end) throws Exception {
        model.will(call -> switch (Findings.step(call)) {
            case REQUEST_CHECK -> new Answered(Finish.COMPLETE, request, new Tokens(1, 1));
            case DRAFT -> new Answered(Finish.COMPLETE, marked().toString(), new Tokens(1, 1));
            case DRAFT_CHECK -> new Answered(Finish.COMPLETE, plan, new Tokens(1, 1));
        });
        UUID job = queue(id("bob"), request("Learn Rust", null));
        Await.until("the job to end", () -> store.find(job).orElseThrow().status().isFinished());

        String seen = bob.get("/api/jobs/" + job).body();
        assertThat(seen).contains(end);
        answers.add(seen);
        answers.add(bob.get("/api/jobs/" + job + "/events").body());
        String list = bob.get("/api/roadmaps").body();
        assertThat(list).contains("[]");
        answers.add(list);
    }

    /** With the marker in every text that a draft has. */
    private static ObjectNode marked() {
        ObjectNode draft = Drafts.valid();
        for (int i = 0; i < draft.get("nodes").size(); i++) {
            Drafts.node(draft, i).put("title", MARKER + " title " + i).put("description", MARKER + " description");
            Drafts.item(draft, i).put("label", MARKER + " item");
            Drafts.resource(draft, i).put("title", MARKER + " resource");
            Drafts.resource(draft, i).put("url", Drafts.resource(draft, i).get("url").asText() + "#" + MARKER);
        }
        return draft;
    }

    private static void assertHidden(String where, String text) {
        assertThat(text.toLowerCase(Locale.ROOT).contains(MARKER)).as("%s holds a refused draft", where).isFalse();
    }
}
