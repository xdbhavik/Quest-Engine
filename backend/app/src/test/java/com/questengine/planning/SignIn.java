package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import java.util.Map;

/** A new account that is signed in. */
final class SignIn {

    private static final String PASSWORD = "correct horse battery";

    private SignIn() {
    }

    static ApiClient with(int port, String username) throws Exception {
        ApiClient client = new ApiClient(port);
        String email = username + "@example.com";
        assertThat(client.post("/api/auth/register",
                Map.of("email", email, "username", username, "password", PASSWORD)).statusCode()).isEqualTo(201);
        assertThat(client.post("/api/auth/login", Map.of("email", email, "password", PASSWORD)).statusCode())
                .isEqualTo(200);
        return client;
    }
}
