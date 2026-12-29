package com.questengine.planning;

import static com.questengine.ApiClient.SESSION;
import static com.questengine.ApiClient.assertError;
import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;

/** Following a job as server-sent events. There is no handler, so the test moves the job itself. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"management.server.port=0",
        "quest-engine.jobs.poll=50ms", "quest-engine.jobs.sweep=1h", "quest-engine.jobs.heartbeat=200ms",
        "quest-engine.jobs.stream-limit=4s", "quest-engine.jobs.streams-per-user=2"})
@Import(PostgresContainer.class)
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
@Timeout(60)
class JobStreamIT {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;
    @Autowired
    private JobService jobs;
    @Autowired
    private JobStreams streams;
    @Autowired
    private JdbcClient jdbc;
    private final List<Events> opened = new ArrayList<>();

    @BeforeEach
    void clear() {
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jdbc.sql("DELETE FROM spring_session").update();
        Jobs.clear(jdbc);
    }

    /** Waits for the server to give up the places, so that the next test starts with all of them. */
    @AfterEach
    void close() throws Exception {
        for (Events events : opened) {
            events.close();
        }
        streams.stop();
        streams.start();
        clear();
    }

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
    void aUserHoldsOnlySoManyStreamsAndGetsThePlaceBackWhenOneEnds() throws Exception {
        ApiClient ann = signIn("ann");
        UUID id = queue("ann");
        ApiClient bob = signIn("bob");
        UUID bobs = queue("bob");
        Events first = open(ann, id);
        Events second = open(ann, id);
        first.data();
        second.data();

        assertError(ann.get("/api/jobs/" + id + "/events"), 429, "TOO_MANY_REQUESTS");
        // Another user's places are their own.
        assertThat(open(bob, bobs).response.statusCode()).isEqualTo(200);

        first.rest();
        second.rest();
        assertThat(open(ann, id).response.statusCode()).isEqualTo(200);
        assertThat(open(ann, id).response.statusCode()).isEqualTo(200);
    }

    @Test
    void aReaderThatLeavesGivesItsPlaceBackBeforeTheLimit(CapturedOutput output) throws Exception {
        ApiClient ann = signIn("ann");
        UUID id = queue("ann");
        long start = System.nanoTime();
        Events first = open(ann, id);
        Events second = open(ann, id);
        first.data();
        second.data();

        first.close();

        // Noticed at a heartbeat, long before the first stream would have ended by itself.
        int status = 0;
        while (status != 200 && System.nanoTime() - start < 3_000_000_000L) {
            Thread.sleep(100);
            Events again = open(ann, id);
            status = again.response.statusCode();
        }
        assertThat(status).isEqualTo(200);
        Thread.sleep(500);
        assertThat(output.getAll()).doesNotContain("\"level\":\"ERROR\"", "Unexpected error");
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

    private UUID queue(String username) {
        UUID user = jdbc.sql("SELECT id FROM users WHERE username = ?").param(username).query(UUID.class).single();
        return jobs.submit(user, JobKind.GENERATE, input("{\"goal\":\"secret goal\"}"), "k").job().id();
    }

    private ApiClient signIn(String username) throws Exception {
        ApiClient client = new ApiClient(port);
        String email = username + "@example.com";
        String password = "correct horse battery";
        assertThat(client.post("/api/auth/register",
                Map.of("email", email, "username", username, "password", password)).statusCode()).isEqualTo(201);
        assertThat(client.post("/api/auth/login", Map.of("email", email, "password", password)).statusCode())
                .isEqualTo(200);
        return client;
    }

    private Events open(ApiClient client, UUID job) throws Exception {
        HttpRequest request = HttpRequest
                .newBuilder(URI.create("http://localhost:" + port + "/api/jobs/" + job + "/events"))
                .header("Accept", "text/event-stream")
                .header("Cookie", SESSION + "=" + client.cookie(SESSION))
                .build();
        Events events = new Events(HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream()));
        opened.add(events);
        return events;
    }

    /** One open stream, read a line at a time. */
    private static final class Events implements AutoCloseable {

        final HttpResponse<InputStream> response;
        private final BufferedReader reader;

        Events(HttpResponse<InputStream> response) {
            this.response = response;
            this.reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8));
        }

        /** The next event's data. */
        String data() throws IOException {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.startsWith("data:")) {
                    return line;
                }
            }
            throw new AssertionError("The stream ended without another event");
        }

        /** Everything until the server ends the stream. */
        List<String> rest() throws IOException {
            return reader.lines().toList();
        }

        @Override
        public void close() throws IOException {
            response.body().close();
        }
    }
}
