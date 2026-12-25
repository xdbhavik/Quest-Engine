package com.questengine.progress;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Starting and abandoning a node over HTTP against real PostgreSQL. */
class NodeStartIT extends ProgressApiTest {

    @Test
    void anAvailableNodeCanBeStartedAndGivenUpAgain() throws Exception {
        Quest quest = diamond(signIn("ann"));

        JsonNode started = quest.done("start", "a");

        assertThat(started.fieldNames()).toIterable().containsExactlyInAnyOrder("nodeKey", "state",
                "prerequisiteReopened", "enrollmentStatus", "progressRevision", "changed");
        assertThat(started.get("state").asText()).isEqualTo("IN_PROGRESS");
        assertThat(started.get("progressRevision").asLong()).isEqualTo(1);
        assertThat(nodes(quest)).containsExactly("a IN_PROGRESS", "b LOCKED", "c LOCKED", "d LOCKED");

        JsonNode abandoned = quest.done("abandon", "a");

        assertThat(abandoned.get("state").asText()).isEqualTo("AVAILABLE");
        assertThat(abandoned.get("progressRevision").asLong()).isEqualTo(2);
        assertThat(nodes(quest)).containsExactly("a AVAILABLE", "b LOCKED", "c LOCKED", "d LOCKED");
        assertThat(jdbc.sql("SELECT count(*) FROM node_progress WHERE started_at IS NOT NULL")
                .query(Integer.class).single()).isZero();
    }

    @Test
    void abandoningKeepsTheChecklist() throws Exception {
        Quest quest = diamond(signIn("ann"));
        quest.done("start", "a");
        jdbc.sql("INSERT INTO checklist_progress (enrollment_id, node_key, checklist_key, done_at) "
                + "VALUES (?::uuid, ?::uuid, gen_random_uuid(), now())")
                .params(quest.id(), quest.keys().get("a")).update();

        quest.done("abandon", "a");

        assertThat(count("checklist_progress")).isOne();
    }

    @Test
    void abandoningAfterAPrerequisiteWasReopenedLocksTheNodeAndClearsItsFlag() throws Exception {
        Quest quest = diamond(signIn("ann"));
        set(quest, "b", NodeState.IN_PROGRESS);
        jdbc.sql("UPDATE node_progress SET prerequisite_reopened = true WHERE state = 'IN_PROGRESS'").update();

        assertThat(quest.done("abandon", "b").get("state").asText()).isEqualTo("LOCKED");

        assertThat(nodes(quest)).containsExactly("a AVAILABLE", "b LOCKED", "c LOCKED", "d LOCKED");
    }

    @ParameterizedTest
    @CsvSource({
        "start, LOCKED", "start, IN_PROGRESS", "start, COMPLETED",
        "abandon, LOCKED", "abandon, AVAILABLE", "abandon, COMPLETED",
        "complete, LOCKED", "complete, AVAILABLE",
        "reopen, LOCKED", "reopen, AVAILABLE", "reopen, IN_PROGRESS"})
    void anIllegalActionNamesTheStateAndWritesNothing(String action, NodeState state) throws Exception {
        Quest quest = diamond(signIn("ann"));
        set(quest, "a", state);

        JsonNode error = assertError(quest.act(action, "a"), 409, "CONFLICT");

        assertThat(error.at("/details/state").asText()).isEqualTo(state.name());
        assertThat(nodes(quest).getFirst()).isEqualTo("a " + state.name());
        assertThat(revision(quest)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"start", "abandon", "complete", "reopen"})
    void aCreditedNodeAllowsNothing(String action) throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = curated();
        JsonNode detail = detail(ann, roadmap);
        Map<String, Object> placed = body(detail, "ADVANCED");
        placed.put("confirmedNodeKeys", List.of(key(detail, 0)));
        String id = start(ann, roadmap, placed);

        JsonNode error = assertError(
                ann.post("/api/enrollments/" + id + "/nodes/" + key(detail, 0) + "/" + action, null),
                409, "CONFLICT");

        assertThat(error.at("/details/state").asText()).isEqualTo("CREDITED");
        // The node after it has all it needs.
        assertThat(ann.post("/api/enrollments/" + id + "/nodes/" + key(detail, 1) + "/start", null).statusCode())
                .isEqualTo(200);
    }

    @ParameterizedTest
    @CsvSource({"start, ABANDONED", "start, PAUSED", "abandon, ABANDONED", "abandon, PAUSED", "complete, ABANDONED",
        "complete, PAUSED", "reopen, ABANDONED", "reopen, PAUSED"})
    void anEnrollmentThatIsNotLiveNamesItsStatus(String action, String status) throws Exception {
        Quest quest = diamond(signIn("ann"));
        set(quest, "a", switch (action) {
            case "abandon", "complete" -> NodeState.IN_PROGRESS;
            case "reopen" -> NodeState.COMPLETED;
            default -> NodeState.AVAILABLE;
        });
        List<String> before = nodes(quest);
        jdbc.sql("UPDATE enrollments SET status = ?").param(status).update();

        JsonNode error = assertError(quest.act(action, "a"), 409, "CONFLICT");

        assertThat(error.at("/details/status").asText()).isEqualTo(status);
        assertThat(nodes(quest)).isEqualTo(before);
        assertThat(revision(quest)).isZero();
    }

    @Test
    void aCompletedEnrollmentCanStillBeWorkedOn() throws Exception {
        Quest quest = diamond(signIn("ann"));
        jdbc.sql("UPDATE enrollments SET status = 'COMPLETED'").update();

        assertThat(quest.done("start", "a").get("enrollmentStatus").asText()).isEqualTo("COMPLETED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"start", "abandon", "complete", "reopen"})
    void onlyTheOwnerWithACsrfTokenCanAct(String action) throws Exception {
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");
        Quest quest = diamond(ann);
        Quest other = diamond(bob);
        set(quest, "a", switch (action) {
            case "start" -> NodeState.AVAILABLE;
            case "reopen" -> NodeState.COMPLETED;
            default -> NodeState.IN_PROGRESS;
        });
        List<String> before = nodes(quest);
        String path = "/api/enrollments/" + quest.id() + "/nodes/";

        assertError(quest.act(bob, action, "a"), 404, "NOT_FOUND");
        assertError(ann.post("/api/enrollments/" + UUID.randomUUID() + "/nodes/" + quest.keys().get("a") + "/"
                + action, null), 404, "NOT_FOUND");
        // A node of another roadmap is not part of this enrollment.
        assertError(ann.post(path + other.keys().get("a") + "/" + action, null), 404, "NOT_FOUND");
        assertError(quest.act(new ApiClient(port), action, "a"), 401, "UNAUTHORIZED");
        assertError(ann.send("POST", path + quest.keys().get("a") + "/" + action, null, Map.of()), 403,
                "FORBIDDEN");
        assertThat(nodes(quest)).isEqualTo(before);
        assertThat(revision(quest)).isZero();
    }

    @Test
    void twoStartsAtOnceStartTheNodeOnce() throws Exception {
        Quest quest = diamond(signIn("ann"));

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> quest.act("start", "a"), () -> quest.act("start", "a"));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 409);
        assertThat(revision(quest)).isEqualTo(1);
    }
}
