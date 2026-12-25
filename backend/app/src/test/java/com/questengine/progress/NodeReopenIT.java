package com.questengine.progress;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Reopening a completed node over HTTP against real PostgreSQL. */
class NodeReopenIT extends ProgressApiTest {

    @Test
    void reopeningLocksWhatIsWaitingAndFlagsWhatWasStartedOrCompleted() throws Exception {
        Quest quest = diamond(signIn("ann"));
        finish(quest, "a");
        finish(quest, "b");

        JsonNode reopened = quest.done("reopen", "a");

        assertThat(reopened.get("state").asText()).isEqualTo("AVAILABLE");
        assertThat(reopened.get("progressRevision").asLong()).isEqualTo(5);
        assertThat(reopened.get("changed")).extracting(node -> node.get("state").asText() + " "
                + node.get("prerequisiteReopened").asBoolean())
                .containsExactlyInAnyOrder("COMPLETED true", "LOCKED false");
        assertThat(nodes(quest)).containsExactly("a AVAILABLE", "b COMPLETED!", "c LOCKED", "d LOCKED");
        assertThat(jdbc.sql("SELECT count(*) FROM node_progress WHERE completed_at IS NOT NULL")
                .query(Integer.class).single()).isOne();
    }

    @Test
    void completingAgainClearsTheFlagAndCountsNothingTwice() throws Exception {
        Quest quest = diamond(signIn("ann"));
        finish(quest, "a");
        quest.done("start", "b");
        quest.done("reopen", "a");
        assertThat(nodes(quest)).containsExactly("a AVAILABLE", "b IN_PROGRESS!", "c LOCKED", "d LOCKED");
        List<String> days = days();

        finish(quest, "a");

        assertThat(nodes(quest)).containsExactly("a COMPLETED", "b IN_PROGRESS", "c AVAILABLE", "d LOCKED");
        assertThat(days()).isEqualTo(days);
    }

    @Test
    void aReopenedNodeWithoutItsPrerequisitesIsLockedAndLosesItsFlag() throws Exception {
        Quest quest = diamond(signIn("ann"));
        finish(quest, "a");
        finish(quest, "b");
        quest.done("reopen", "a");

        assertThat(quest.done("reopen", "b").get("state").asText()).isEqualTo("LOCKED");

        assertThat(nodes(quest)).containsExactly("a AVAILABLE", "b LOCKED", "c LOCKED", "d LOCKED");
    }

    @Test
    void reopeningAGoalMakesTheEnrollmentActiveAndAnotherNodeDoesNot() throws Exception {
        Quest quest = quest(signIn("ann"), List.of(step("a"), goal("b")), "a>b");
        finish(quest, "a");
        finish(quest, "b");

        assertThat(quest.done("reopen", "a").get("enrollmentStatus").asText()).isEqualTo("COMPLETED");
        assertThat(quest.done("reopen", "b").get("enrollmentStatus").asText()).isEqualTo("ACTIVE");
        assertThat(read(quest.client(), quest.id()).get("status").asText()).isEqualTo("ACTIVE");
    }

    @Test
    void aGoalCannotBeReopenedWhileANewerEnrollmentIsLive() throws Exception {
        Quest quest = quest(signIn("ann"), List.of(goal("a")));
        finish(quest, "a");
        Quest newer = enrolled(quest.client(), quest.roadmap());

        JsonNode error = assertError(quest.act("reopen", "a"), 409, "CONFLICT");

        assertThat(error.at("/details/enrollmentId").asText()).isEqualTo(newer.id());
        assertThat(nodes(quest)).containsExactly("a COMPLETED");
        assertThat(revision(quest)).isEqualTo(2);
    }

    @Test
    void reopeningAGoalAndEnrollingAgainAtOnceLeaveOneLiveEnrollment() throws Exception {
        ApiClient ann = signIn("ann");
        Quest quest = quest(ann, List.of(goal("a")));
        finish(quest, "a");
        UUID roadmap = quest.roadmap();
        Object body = body(detail(ann, roadmap), "BEGINNER");

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> quest.act("reopen", "a"), () -> enroll(ann, roadmap, body));

        assertThat(answers).extracting(HttpResponse::statusCode).filteredOn(code -> code == 409).hasSize(1);
        assertThat(jdbc.sql("SELECT count(*) FROM enrollments WHERE status = 'ACTIVE'")
                .query(Integer.class).single()).isOne();
    }

    @Test
    void enrollingAgainJustBeforeAGoalIsReopenedRefusesTheReopen() throws Exception {
        ApiClient ann = signIn("ann");
        Quest quest = quest(ann, List.of(goal("a")));
        finish(quest, "a");
        UUID roadmap = quest.roadmap();
        Object body = body(detail(ann, roadmap), "BEGINNER");

        // Requests take the user row in the order they arrive.
        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> enroll(ann, roadmap, body), () -> quest.act("reopen", "a"));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(201, 409);
        JsonNode error = assertError(answers.getLast(), 409, "CONFLICT");
        assertThat(error.at("/details/enrollmentId").asText())
                .isEqualTo(ApiClient.body(answers.getFirst()).get("id").asText());
        assertThat(read(ann, quest.id()).get("status").asText()).isEqualTo("COMPLETED");
        assertThat(revision(quest)).isEqualTo(2);
    }

    @Test
    void reopeningAPrerequisiteWhileItsSuccessorCompletesLeavesTheSuccessorConsistent() throws Exception {
        Quest quest = diamond(signIn("ann"));
        finish(quest, "a");
        quest.done("start", "b");

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> quest.act("reopen", "a"), () -> quest.act("complete", "b"));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(200, 200);
        assertThat(nodes(quest)).containsExactly("a AVAILABLE", "b COMPLETED!", "c LOCKED", "d LOCKED");
    }

    private static void finish(Quest quest, String node) throws Exception {
        quest.done("start", node);
        quest.done("complete", node);
    }

    private List<String> days() {
        return jdbc.sql("SELECT concat_ws(' ', activity_date, tasks_completed, qualifying::text) "
                + "FROM daily_activity_log ORDER BY activity_date").query(String.class).list();
    }
}
