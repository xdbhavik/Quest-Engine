package com.questengine.blueprint;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import com.questengine.TestData;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** What the roadmap tests share: a running application on real PostgreSQL and signed-in users. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@Import(PostgresContainer.class)
abstract class RoadmapApiTest {

    private static final String PASSWORD = "correct horse battery";

    @LocalServerPort
    int port;
    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    @AfterEach
    void clear() {
        // Other test classes may share the database and delete users, which roadmaps would block.
        TestData.truncateRoadmaps(jdbc);
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("DELETE FROM spring_session").update();
    }

    ApiClient signIn(String username) throws Exception {
        return signIn(username, "USER");
    }

    ApiClient signIn(String username, String role) throws Exception {
        ApiClient client = new ApiClient(port);
        String email = username + "@example.com";
        assertThat(client.post("/api/auth/register",
                Map.of("email", email, "username", username, "password", PASSWORD)).statusCode()).isEqualTo(201);
        jdbc.sql("UPDATE users SET role = ? WHERE username = ?").params(role, username).update();
        assertThat(client.post("/api/auth/login", Map.of("email", email, "password", PASSWORD)).statusCode())
                .isEqualTo(200);
        return client;
    }

    static String create(ApiClient client) throws Exception {
        var response = client.post("/api/roadmaps", Map.of("title", "Learn C++"));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return ApiClient.body(response).get("id").asText();
    }

    int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }

    Map<String, Object> roadmapRow(String id) {
        return jdbc.sql("SELECT * FROM roadmaps WHERE id = ?").param(UUID.fromString(id)).query().singleRow();
    }
}
