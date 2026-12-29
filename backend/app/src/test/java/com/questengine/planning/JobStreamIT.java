package com.questengine.planning;

import static com.questengine.ApiClient.SESSION;
import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;

/** Following a job as server-sent events. There is no handler, so the test moves the job itself. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"management.server.port=0",
        "quest-engine.jobs.poll=50ms", "quest-engine.jobs.sweep=1h", "quest-engine.jobs.heartbeat=200ms",
        "quest-engine.jobs.stream-limit=4s", "quest-engine.jobs.streams-per-user=2"})
@Import(PostgresContainer.class)
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
@Timeout(60)
class JobStreamIT extends JobStreamSupport {

    @Test
    void theStateComesFirstThenEachChangeAndTheStreamEndsWithTheJob(CapturedOutput output) throws Exception {
        ApiClient ann = signIn("ann");
        UUID id = queue("ann");

        Events events = open(ann, id);
        assertThat(events.response.statusCode()).isEqualTo(200);
        assertThat(events.response.headers().firstValue("Content-Type").orElse("")).startsWith("text/event-stream");
        assertThat(events.response.headers().firstValue("X-Accel-Buffering")).hasValue("no");
        assertThat(events.data()).contains("\"status\":\"QUEUED\"").doesNotContain("secret goal");

        jdbc.sql("UPDATE generation_jobs SET status = 'RUNNING', attempts = 1, lease_owner = gen_random_uuid(), "
                + "lease_expires_at = now() + interval '1 minute'").update();
        assertThat(events.data()).contains("\"status\":\"RUNNING\"", "\"attempts\":1");

        jdbc.sql("UPDATE generation_jobs SET status = 'FAILED', error_code = 'BAD_OUTPUT', lease_owner = NULL, "
                + "lease_expires_at = NULL").update();
        assertThat(events.data()).contains("\"status\":\"FAILED\"", "\"errorCode\":\"BAD_OUTPUT\"");

        assertThat(events.rest()).noneMatch(line -> line.startsWith("data:"));
        // Ending the stream dispatches the request again, which must not be refused or fail.
        Thread.sleep(300);
        assertThat(output.getAll()).doesNotContain("AccessDenied", "Unable to handle the Spring Security Exception",
                "AsyncRequestTimeoutException");
    }

    @Test
    void aQuietStreamSendsHeartbeatsAndEndsAtTheLimit() throws Exception {
        ApiClient ann = signIn("ann");
        UUID id = queue("ann");
        long start = System.nanoTime();

        List<String> lines = open(ann, id).rest();

        assertThat(lines).filteredOn(line -> line.startsWith("data:")).hasSize(1);
        assertThat(lines).filteredOn(line -> line.equals(":heartbeat")).hasSizeGreaterThan(3);
        assertThat((System.nanoTime() - start) / 1_000_000).isBetween(3_500L, 8_000L);
    }

    @Test
    void aFinishedJobGivesOneEventAndEnds() throws Exception {
        ApiClient ann = signIn("ann");
        UUID id = queue("ann");
        jdbc.sql("UPDATE generation_jobs SET status = 'SUCCEEDED'").update();

        assertThat(open(ann, id).rest()).filteredOn(line -> line.startsWith("data:")).singleElement()
                .asString().contains("SUCCEEDED");
    }

    @Test
    void onlyTheOwnerCanFollowAJob() throws Exception {
        signIn("ann");
        ApiClient bob = signIn("bob");
        UUID id = queue("ann");

        assertError(bob.get("/api/jobs/" + id + "/events"), 404, "NOT_FOUND");
        assertError(bob.get("/api/jobs/" + UUID.randomUUID() + "/events"), 404, "NOT_FOUND");
        assertError(new ApiClient(port).get("/api/jobs/" + id + "/events"), 401, "UNAUTHORIZED");
    }

    @Test
    void aStreamOpenAtSignOutEndsByItsLimitAndCannotBeOpenedAgain() throws Exception {
        ApiClient ann = signIn("ann");
        UUID id = queue("ann");
        String session = ann.cookie(SESSION);
        long start = System.nanoTime();
        Events events = open(ann, id);
        events.data();

        assertThat(ann.post("/api/auth/logout", null).statusCode()).isEqualTo(204);

        assertError(new ApiClient(port).setCookie(SESSION, session).get("/api/jobs/" + id + "/events"), 401,
                "UNAUTHORIZED");
        // The open one is not cut short, but the limit still ends it.
        events.rest();
        assertThat((System.nanoTime() - start) / 1_000_000).isBetween(3_500L, 8_000L);
    }

    @Test
    void stoppingEndsEveryStream() throws Exception {
        ApiClient ann = signIn("ann");
        UUID id = queue("ann");
        Events events = open(ann, id);
        events.data();
        long start = System.nanoTime();

        streams.stop();

        events.rest();
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(2_000L);
        assertError(ann.get("/api/jobs/" + id + "/events"), 503, "SERVICE_UNAVAILABLE");
    }
}
