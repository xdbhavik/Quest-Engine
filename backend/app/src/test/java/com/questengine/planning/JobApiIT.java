package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static com.questengine.ApiClient.body;
import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Reading a job over HTTP. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@Import(PostgresContainer.class)
class JobApiIT {

    @LocalServerPort
    private int port;
    @Autowired
    private JobService jobs;
    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jdbc.sql("DELETE FROM spring_session").update();
        Jobs.clear(jdbc);
    }

    @Test
    void theOwnerSeesTheStateButNeitherInputNorErrorDetails() throws Exception {
        ApiClient ann = signIn("ann");
        UUID id = queue("ann");
        jdbc.sql("UPDATE generation_jobs SET status = 'FAILED', attempts = 3, error_code = 'BAD_OUTPUT', "
                + "error_details = '{\"inner\":\"detail-7f3a\"}'").update();

        HttpResponse<String> response = ann.get("/api/jobs/" + id);

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode job = body(response);
        assertThat(job.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "kind", "status", "attempts",
                "resultVersionId", "errorCode", "deadlineAt", "createdAt", "updatedAt", "message", "healthNotice",
                "previewState", "previewExpiresAt", "enrollmentId");
        assertThat(job.get("message").isNull()).as("no policy, so no words").isTrue();
        for (String none : List.of("healthNotice", "previewState", "previewExpiresAt", "enrollmentId")) {
            assertThat(job.get(none).isNull()).as(none).isTrue();
        }
        assertThat(job.get("id").asText()).isEqualTo(id.toString());
        assertThat(job.get("status").asText()).isEqualTo("FAILED");
        assertThat(job.get("attempts").asInt()).isEqualTo(3);
        assertThat(job.get("errorCode").asText()).isEqualTo("BAD_OUTPUT");
        assertThat(response.body()).doesNotContain("detail-7f3a", "secret goal");
    }

    @Test
    void theErrorsForTheNextAttemptAreNotReturned() throws Exception {
        ApiClient ann = signIn("ann");
        UUID id = queue("ann");
        jdbc.sql("UPDATE generation_jobs SET retry_errors = '{\"inner\":\"detail-7f3a\"}'").update();

        assertThat(ann.get("/api/jobs/" + id).body()).contains("QUEUED").doesNotContain("detail-7f3a", "retry");
    }

    @Test
    void someoneElsesJobLooksLikeAMissingOne() throws Exception {
        signIn("ann");
        ApiClient bob = signIn("bob");
        UUID id = queue("ann");

        HttpResponse<String> theirs = bob.get("/api/jobs/" + id);
        HttpResponse<String> missing = bob.get("/api/jobs/" + UUID.randomUUID());

        assertError(theirs, 404, "NOT_FOUND");
        assertThat(missing.body()).isEqualTo(theirs.body());
    }

    @Test
    void signingInIsNeededAndTheIdMustBeAUuid() throws Exception {
        assertError(new ApiClient(port).get("/api/jobs/" + UUID.randomUUID()), 401, "UNAUTHORIZED");
        assertThat(signIn("ann").get("/api/jobs/nonsense").statusCode()).isEqualTo(400);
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
}
