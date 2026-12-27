package com.questengine.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import com.questengine.TestData;
import com.questengine.blueprint.CuratedRoadmaps;
import com.questengine.identity.SystemAccount;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** What the tests of enrollments over HTTP against real PostgreSQL share. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@Import(PostgresContainer.class)
abstract class EnrollmentApiTest {

    static final String PASSWORD = "correct horse battery";

    @LocalServerPort
    int port;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private ApplicationContext context;
    @Autowired
    private SystemAccount systemAccount;
    @TempDir
    private Path temporary;

    @BeforeEach
    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM daily_activity_log").update();
        TestData.truncateRoadmaps(jdbc);
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("DELETE FROM spring_session").update();
        systemAccount.ensure();
    }

    /** Sends the requests while another transaction holds the rows, then changes what it likes and commits. */
    @SafeVarargs
    final List<HttpResponse<String>> whileLocked(String lock, String change,
            Callable<HttpResponse<String>>... requests) throws Exception {
        List<CompletableFuture<HttpResponse<String>>> answers = new ArrayList<>();
        try (Connection holder = dataSource.getConnection(); Statement sql = holder.createStatement()) {
            holder.setAutoCommit(false);
            sql.executeQuery(lock).close();
            for (Callable<HttpResponse<String>> request : requests) {
                answers.add(CompletableFuture.supplyAsync(() -> {
                    try {
                        return request.call();
                    } catch (Exception ex) {
                        throw new IllegalStateException(ex);
                    }
                }));
                waitForBlocked(answers.size());
            }
            if (change != null) {
                sql.executeUpdate(change);
            }
            holder.commit();
        }
        List<HttpResponse<String>> responses = new ArrayList<>();
        for (CompletableFuture<HttpResponse<String>> answer : answers) {
            responses.add(answer.get(30, TimeUnit.SECONDS));
        }
        return responses;
    }

    void waitForBlocked(int requests) throws InterruptedException {
        for (int i = 0; i < 400; i++) {
            if (jdbc.sql("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'")
                    .query(Integer.class).single() >= requests) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Fewer than " + requests + " requests waited for the lock");
    }

    UUID curated() {
        return CuratedRoadmaps.load(context, temporary, "made-up");
    }

    UUID branching() {
        return CuratedRoadmaps.branching(context, temporary, "rehearsal");
    }

    ApiClient signIn(String username) throws Exception {
        ApiClient client = new ApiClient(port);
        String email = username + "@example.com";
        assertThat(client.post("/api/auth/register",
                Map.of("email", email, "username", username, "password", PASSWORD)).statusCode()).isEqualTo(201);
        assertThat(client.post("/api/auth/login", Map.of("email", email, "password", PASSWORD)).statusCode())
                .isEqualTo(200);
        return client;
    }

    static UUID create(ApiClient client) throws Exception {
        HttpResponse<String> response = client.post("/api/roadmaps", Map.of("title", "Mine"));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return UUID.fromString(ApiClient.body(response).get("id").asText());
    }

    /** An own roadmap with one saved version: a single required goal. */
    static UUID manual(ApiClient client) throws Exception {
        UUID roadmap = create(client);
        save(client, roadmap, null);
        return roadmap;
    }

    static void save(ApiClient client, UUID roadmap, String base) throws Exception {
        Map<String, Object> draft = new HashMap<>();
        draft.put("baseVersionId", base);
        draft.put("nodes", List.of(Map.of("key", "new:a", "title", "Only step", "tier", 1, "estimatedMinutes", 30,
                "requiredGoal", true, "checklist", List.of(), "resources", List.of())));
        draft.put("edges", List.of());
        HttpResponse<String> response = client.put("/api/roadmaps/" + roadmap + "/draft", draft);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    }

    static JsonNode detail(ApiClient client, UUID roadmap) throws Exception {
        HttpResponse<String> response = client.get("/api/roadmaps/" + roadmap);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return ApiClient.body(response);
    }

    /** The key of a node by its place in the version. In the catalog template the first step is listed first. */
    static String key(JsonNode detail, int index) {
        return detail.at("/latestVersion/nodes/" + index + "/key").asText();
    }

    static Map<String, Object> body(JsonNode detail, String level) {
        Map<String, Object> body = new HashMap<>();
        body.put("versionId", detail.get("latestVersionId").asText());
        body.put("startingLevel", level);
        body.put("confirmedNodeKeys", List.of());
        return body;
    }

    static HttpResponse<String> enroll(ApiClient client, UUID roadmap, Object body) throws Exception {
        return client.post("/api/roadmaps/" + roadmap + "/enroll", body);
    }

    /** Each progress row as the end of its title and its state, such as {@code first AVAILABLE}. */
    List<String> states() {
        return jdbc.sql("SELECT replace(n.title, 'Step ', '') || ' ' || p.state FROM node_progress p "
                + "JOIN enrollments e ON e.id = p.enrollment_id "
                + "JOIN nodes n ON n.version_id = e.version_id AND n.node_key = p.node_key")
                .query(String.class).list();
    }

    void nothingWritten() {
        assertThat(count("enrollments")).isZero();
        assertThat(count("node_progress")).isZero();
        assertThat(count("placement_credits")).isZero();
    }

    int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }

    static String start(ApiClient client, UUID roadmap, Object body) throws Exception {
        HttpResponse<String> response = enroll(client, roadmap, body);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return ApiClient.body(response).get("id").asText();
    }

    static JsonNode read(ApiClient client, String id) throws Exception {
        HttpResponse<String> response = client.get("/api/enrollments/" + id);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return ApiClient.body(response);
    }
}
