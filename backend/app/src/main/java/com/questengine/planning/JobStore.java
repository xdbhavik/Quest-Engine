package com.questengine.planning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Every statement on the job table. All times are the database's. */
@Repository
class JobStore {

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    JobStore(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Empty if the user already has a job with this request key. */
    Optional<Job> insert(UUID userId, JobKind kind, JsonNode input, String requestKey, Duration deadline) {
        return jdbc.sql("""
                        INSERT INTO generation_jobs (user_id, kind, input_json, client_request_key, deadline_at)
                        VALUES (:user, :kind, CAST(:input AS jsonb), :key, now() + make_interval(secs => :seconds))
                        ON CONFLICT (user_id, client_request_key) DO NOTHING
                        RETURNING *
                        """)
                .param("user", userId)
                .param("kind", kind.name())
                .param("input", write(input))
                .param("key", requestKey)
                .param("seconds", seconds(deadline))
                .query(this::job)
                .optional();
    }

    /** The user's job with this request key, if it asked for the same thing. Inputs are compared as JSON values. */
    Optional<Job> findSameRequest(UUID userId, JobKind kind, JsonNode input, String requestKey) {
        return jdbc.sql("""
                        SELECT * FROM generation_jobs
                        WHERE user_id = :user AND client_request_key = :key AND kind = :kind
                          AND input_json = CAST(:input AS jsonb)
                        """)
                .param("user", userId)
                .param("key", requestKey)
                .param("kind", kind.name())
                .param("input", write(input))
                .query(this::job)
                .optional();
    }

    Optional<Job> find(UUID id) {
        return jdbc.sql("SELECT * FROM generation_jobs WHERE id = ?").param(id).query(this::job).optional();
    }

    private static double seconds(Duration duration) {
        return duration.toMillis() / 1000.0;
    }

    private String write(JsonNode node) {
        try {
            return json.writeValueAsString(node);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("The input cannot be written as JSON");
        }
    }

    private Job job(ResultSet row, int number) throws SQLException {
        try {
            return new Job(
                    row.getObject("id", UUID.class),
                    row.getObject("user_id", UUID.class),
                    JobKind.valueOf(row.getString("kind")),
                    JobStatus.valueOf(row.getString("status")),
                    row.getInt("attempts"),
                    json.readTree(row.getString("input_json")),
                    row.getObject("result_version_id", UUID.class),
                    row.getString("error_code"),
                    row.getObject("lease_owner", UUID.class),
                    row.getTimestamp("deadline_at").toInstant(),
                    row.getTimestamp("created_at").toInstant(),
                    row.getTimestamp("updated_at").toInstant());
        } catch (JsonProcessingException ex) {
            // The column is jsonb, so this cannot happen. The message would repeat the input.
            throw new IllegalStateException("A stored job input cannot be read");
        }
    }
}
