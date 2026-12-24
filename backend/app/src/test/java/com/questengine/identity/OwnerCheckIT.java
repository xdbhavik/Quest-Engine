package com.questengine.identity;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** The owner check and the admin rule, over HTTP with real sessions. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@Import({PostgresContainer.class, OwnerCheckIT.Routes.class})
class OwnerCheckIT {

    private static final String PASSWORD = "correct horse battery";

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void clear() {
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("DELETE FROM spring_session").update();
    }

    @Test
    void theOwnerIsAllowedAndOthersSeeNothing() throws Exception {
        ApiClient owner = signIn("ann", "USER");
        ApiClient other = signIn("bob", "USER");
        String item = owner.post("/api/test/owned", null).body().replace("\"", "");

        assertThat(owner.get("/api/test/owned/" + item).statusCode()).isEqualTo(200);

        HttpResponse<String> theirs = other.get("/api/test/owned/" + item);
        HttpResponse<String> missing = other.get("/api/test/owned/" + UUID.randomUUID());
        assertError(theirs, 404, "NOT_FOUND");
        assertThat(missing.statusCode()).isEqualTo(theirs.statusCode());
        assertThat(missing.body()).isEqualTo(theirs.body());
    }

    @Test
    void anAdministratorHasNoBypass() throws Exception {
        ApiClient owner = signIn("ann", "USER");
        ApiClient admin = signIn("root", "ADMIN");
        String item = owner.post("/api/test/owned", null).body().replace("\"", "");

        HttpResponse<String> theirs = admin.get("/api/test/owned/" + item);

        assertError(theirs, 404, "NOT_FOUND");
        assertThat(theirs.body()).isEqualTo(admin.get("/api/test/owned/" + UUID.randomUUID()).body());
    }

    @Test
    void adminPathsAreForAdministratorsOnly() throws Exception {
        assertError(new ApiClient(port).get("/api/admin/ping"), 401, "UNAUTHORIZED");
        assertError(signIn("ann", "USER").get("/api/admin/ping"), 403, "FORBIDDEN");
        // The rule covers paths with no handler too, so it cannot be used to probe for them.
        assertError(signIn("bob", "USER").get("/api/admin/nope"), 403, "FORBIDDEN");
        assertThat(signIn("root", "ADMIN").get("/api/admin/ping").statusCode()).isEqualTo(200);
    }

    private ApiClient signIn(String username, String role) throws Exception {
        ApiClient client = new ApiClient(port);
        String email = username + "@example.com";
        assertThat(client.post("/api/auth/register",
                Map.of("email", email, "username", username, "password", PASSWORD)).statusCode()).isEqualTo(201);
        jdbc.sql("UPDATE users SET role = ? WHERE username = ?").params(role, username).update();
        assertThat(client.post("/api/auth/login", Map.of("email", email, "password", PASSWORD)).statusCode())
                .isEqualTo(200);
        return client;
    }

    /** Stands in for the roadmaps and enrollments that later packages add. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Routes {

        @Bean
        OwnedItems ownedItems(OwnerCheck owners, CurrentUser currentUser) {
            return new OwnedItems(owners, currentUser);
        }
    }

    @RestController
    static class OwnedItems {

        private final Map<UUID, UUID> ownersByItem = new ConcurrentHashMap<>();
        private final OwnerCheck owners;
        private final CurrentUser currentUser;

        OwnedItems(OwnerCheck owners, CurrentUser currentUser) {
            this.owners = owners;
            this.currentUser = currentUser;
        }

        @PostMapping("/api/test/owned")
        UUID create() {
            UUID id = UUID.randomUUID();
            ownersByItem.put(id, currentUser.id());
            return id;
        }

        @GetMapping("/api/test/owned/{id}")
        UUID read(@PathVariable UUID id) {
            Optional<Map.Entry<UUID, UUID>> item = Optional.ofNullable(ownersByItem.get(id))
                    .map(owner -> Map.entry(id, owner));
            return owners.require(item, Map.Entry::getValue).getKey();
        }

        @GetMapping("/api/admin/ping")
        String ping() {
            return "pong";
        }
    }
}
