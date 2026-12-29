package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Accounts and rows for the job tests. */
final class Jobs {

    private Jobs() {
    }

    static void clear(JdbcClient jdbc) {
        jdbc.sql("DELETE FROM generation_jobs").update();
        jdbc.sql("DELETE FROM users").update();
    }

    static UUID user(JdbcClient jdbc, String name) {
        return jdbc.sql("INSERT INTO users (email, username, password_hash, timezone, daily_budget_minutes) "
                        + "VALUES (?, ?, '{noop}x', 'UTC', 60) RETURNING id")
                .params(name + "@example.com", name)
                .query(UUID.class).single();
    }

    static JsonNode input(String json) {
        try {
            return new ObjectMapper().readTree(json);
        } catch (java.io.IOException ex) {
            throw new IllegalArgumentException(ex);
        }
    }
}
