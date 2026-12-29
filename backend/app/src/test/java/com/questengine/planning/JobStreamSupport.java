package com.questengine.planning;

import static com.questengine.ApiClient.SESSION;
import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/** What the tests of job streams share. There is no handler, so a test moves the job itself. */
abstract class JobStreamSupport {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort
    protected int port;
    @Autowired
    protected JobService jobs;
    @Autowired
    protected JobStreams streams;
    @Autowired
    protected JdbcClient jdbc;
    protected final List<Events> opened = new ArrayList<>();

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

    UUID queue(String username) {
        UUID user = jdbc.sql("SELECT id FROM users WHERE username = ?").param(username).query(UUID.class).single();
        return jobs.submit(user, JobKind.GENERATE, input("{\"goal\":\"secret goal\"}"), "k").job().id();
    }

    ApiClient signIn(String username) throws Exception {
        ApiClient client = new ApiClient(port);
        String email = username + "@example.com";
        String password = "correct horse battery";
        assertThat(client.post("/api/auth/register",
                Map.of("email", email, "username", username, "password", password)).statusCode()).isEqualTo(201);
        assertThat(client.post("/api/auth/login", Map.of("email", email, "password", password)).statusCode())
                .isEqualTo(200);
        return client;
    }

    Events open(ApiClient client, UUID job) throws Exception {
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
    static final class Events implements AutoCloseable {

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
