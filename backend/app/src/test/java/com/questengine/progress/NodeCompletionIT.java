package com.questengine.progress;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Completing a node over HTTP against real PostgreSQL. */
class NodeCompletionIT extends ProgressApiTest {

    @MockitoBean
    private Clock clock;

    private final LocalDate today = LocalDate.now(ZoneOffset.UTC);

    @BeforeEach
    void noon() {
        at(today.atTime(12, 0).toInstant(ZoneOffset.UTC));
    }

    @AfterEach
    void dropFailure() {
        jdbc.sql("DROP TRIGGER IF EXISTS refuse_revision ON enrollments").update();
        jdbc.sql("DROP FUNCTION IF EXISTS refuse_revision()").update();
    }

    @Test
    void completingUnlocksOnlyWhatHasEveryPrerequisiteAndTheGoalCompletesTheEnrollment() throws Exception {
        Quest quest = diamond(signIn("ann"));

        JsonNode first = finish(quest, "a");

        assertThat(first.get("state").asText()).isEqualTo("COMPLETED");
        assertThat(first.get("enrollmentStatus").asText()).isEqualTo("ACTIVE");
        assertThat(first.get("progressRevision").asLong()).isEqualTo(2);
        assertThat(first.get("changed")).extracting(node -> node.get("state").asText())
                .containsExactly("AVAILABLE", "AVAILABLE");
        assertThat(nodes(quest)).containsExactly("a COMPLETED", "b AVAILABLE", "c AVAILABLE", "d LOCKED");

        assertThat(finish(quest, "b").get("changed")).isEmpty();
        assertThat(nodes(quest)).containsExactly("a COMPLETED", "b COMPLETED", "c AVAILABLE", "d LOCKED");
        finish(quest, "c");
        JsonNode last = finish(quest, "d");

        assertThat(last.get("enrollmentStatus").asText()).isEqualTo("COMPLETED");
        assertThat(read(quest.client(), quest.id()).get("status").asText()).isEqualTo("COMPLETED");
        assertThat(revision(quest)).isEqualTo(8);
        assertThat(days()).containsExactly(today + " 4 274 true");
        assertThat(jdbc.sql("SELECT total_xp FROM users WHERE username = 'ann'").query(Long.class).single()).isEqualTo(274);
        assertThat(jdbc.sql("SELECT count(*) FROM node_progress WHERE completed_at IS NOT NULL "
                + "AND counted_on = ?").param(today).query(Integer.class).single()).isEqualTo(4);
    }

    @Test
    void everyRequiredGoalIsNeeded() throws Exception {
        Quest quest = quest(signIn("ann"), List.of(goal("a"), goal("b")));

        assertThat(finish(quest, "a").get("enrollmentStatus").asText()).isEqualTo("ACTIVE");
        assertThat(finish(quest, "b").get("enrollmentStatus").asText()).isEqualTo("COMPLETED");    }

    @Test
    void aCreditedPrerequisiteCountsTowardsUnlockingAndTheGoal() throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = curated();
        JsonNode detail = detail(ann, roadmap);
        Map<String, Object> placed = body(detail, "ADVANCED");
        placed.put("confirmedNodeKeys", List.of(key(detail, 0)));
        String path = "/api/enrollments/" + start(ann, roadmap, placed) + "/nodes/" + key(detail, 1);

        assertThat(ann.post(path + "/start", null).statusCode()).isEqualTo(200);
        HttpResponse<String> response = ann.post(path + "/complete", null);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(ApiClient.body(response).get("enrollmentStatus").asText()).isEqualTo("COMPLETED");
    }

    @Test
    void completingAgainSucceedsAndDoesNothing() throws Exception {
        Quest quest = diamond(signIn("ann"));
        finish(quest, "a");
        List<String> before = rows();

        JsonNode again = quest.done("complete", "a");

        assertThat(again.get("state").asText()).isEqualTo("COMPLETED");
        assertThat(again.get("progressRevision").asLong()).isEqualTo(2);
        assertThat(again.get("changed")).isEmpty();
        assertThat(rows()).isEqualTo(before);
        assertThat(days()).containsExactly(today + " 1 6 true");
    }

    @Test
    void aNodeIsCountedOnItsFirstCompletionOnly() throws Exception {
        Quest quest = diamond(signIn("ann"));
        finish(quest, "a");
        set(quest, "a", NodeState.IN_PROGRESS);
        at(today.plusDays(1).atTime(12, 0).toInstant(ZoneOffset.UTC));

        quest.done("complete", "a");

        assertThat(days()).containsExactly(today + " 1 6 true");
        assertThat(jdbc.sql("SELECT counted_on FROM node_progress WHERE counted_on IS NOT NULL")
                .query(LocalDate.class).single()).isEqualTo(today);
    }

    @Test
    void onlyATaskOfFiveMinutesQualifiesTheDay() throws Exception {
        Quest quest = quest(signIn("ann"), List.of(new Step("a", 4, false), new Step("b", 5, true)),
                "a>b");

        finish(quest, "a");
        assertThat(days()).containsExactly(today + " 1 5 false");

        finish(quest, "b");
        assertThat(days()).containsExactly(today + " 2 260 true");
    }

    @Test
    void theDayIsTheLearnersOwn() throws Exception {
        ApiClient ann = signIn("ann");
        jdbc.sql("UPDATE users SET timezone = 'Asia/Kolkata'").update();
        Quest quest = quest(ann, List.of(goal("a"), goal("b")));
        // Midnight in Kolkata is half past six in the evening, UTC.
        Instant midnight = today.atTime(18, 30).toInstant(ZoneOffset.UTC);

        at(midnight.minusSeconds(1));
        finish(quest, "a");
        at(midnight);
        finish(quest, "b");

        assertThat(days()).containsExactly(today + " 1 6 true", today.plusDays(1) + " 1 256 true");
    }

    @Test
    void completingAPrerequisiteClearsTheFlagAndAFlaggedNodeKeepsItsOwn() throws Exception {
        Quest quest = diamond(signIn("ann"));
        set(quest, "b", NodeState.IN_PROGRESS);
        set(quest, "c", NodeState.COMPLETED);
        jdbc.sql("UPDATE node_progress SET prerequisite_reopened = true WHERE state IN ('IN_PROGRESS', 'COMPLETED')")
                .update();

        JsonNode flagged = quest.done("complete", "b");

        assertThat(flagged.get("prerequisiteReopened").asBoolean()).isTrue();
        assertThat(nodes(quest)).containsExactly("a AVAILABLE", "b COMPLETED!", "c COMPLETED!", "d AVAILABLE");

        finish(quest, "a");

        assertThat(nodes(quest)).containsExactly("a COMPLETED", "b COMPLETED", "c COMPLETED", "d AVAILABLE");
    }

    @Test
    void aFailurePartWayWritesNothing() throws Exception {
        Quest quest = diamond(signIn("ann"));
        quest.done("start", "a");
        List<String> before = nodes(quest);
        // The revision is the last thing written.
        jdbc.sql("CREATE FUNCTION refuse_revision() RETURNS trigger LANGUAGE plpgsql AS "
                + "$$ BEGIN RAISE EXCEPTION 'refused'; END $$").update();
        jdbc.sql("CREATE TRIGGER refuse_revision BEFORE UPDATE ON enrollments "
                + "FOR EACH ROW EXECUTE FUNCTION refuse_revision()").update();

        assertThat(quest.act("complete", "a").statusCode()).isEqualTo(500);

        assertThat(nodes(quest)).isEqualTo(before);
        assertThat(revision(quest)).isEqualTo(1);
        assertThat(count("daily_activity_log")).isZero();
        assertThat(count("xp_ledger")).isZero();
        assertThat(jdbc.sql("SELECT total_xp FROM users WHERE username = 'ann'").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM node_progress WHERE counted_on IS NOT NULL")
                .query(Integer.class).single()).isZero();
    }

    @Test
    void twoCompletionsOfOneNodeAtOnceHaveOneEffect() throws Exception {
        Quest quest = diamond(signIn("ann"));
        quest.done("start", "a");

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> quest.act("complete", "a"), () -> quest.act("complete", "a"));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(200, 200);
        assertThat(revision(quest)).isEqualTo(2);
        assertThat(days()).containsExactly(today + " 1 6 true");
        assertThat(count("xp_ledger")).isOne();
    }

    @Test
    void twoPrerequisitesCompletedAtOnceStillUnlockWhatFollows() throws Exception {
        Quest quest = diamond(signIn("ann"));
        finish(quest, "a");
        quest.done("start", "b");
        quest.done("start", "c");

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> quest.act("complete", "b"), () -> quest.act("complete", "c"));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(200, 200);
        assertThat(nodes(quest)).containsExactly("a COMPLETED", "b COMPLETED", "c COMPLETED", "d AVAILABLE");
    }

    @Test
    void twoEnrollmentsShareOneDay() throws Exception {
        ApiClient ann = signIn("ann");
        Quest first = diamond(ann);
        Quest second = diamond(ann);
        first.done("start", "a");
        second.done("start", "a");

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> first.act("complete", "a"), () -> second.act("complete", "a"));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(200, 200);
        assertThat(days()).containsExactly(today + " 2 12 true");
    }

    @Test
    void aCompletionWaitingForAnEndedEnrollmentIsRefused() throws Exception {
        Quest quest = diamond(signIn("ann"));
        quest.done("start", "a");
        List<String> before = nodes(quest);

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM enrollments FOR UPDATE",
                "UPDATE enrollments SET status = 'ABANDONED'", () -> quest.act("complete", "a"));

        JsonNode error = assertError(answers.getFirst(), 409, "CONFLICT");
        assertThat(error.at("/details/status").asText()).isEqualTo("ABANDONED");
        assertThat(nodes(quest)).isEqualTo(before);
        assertThat(revision(quest)).isEqualTo(1);
        assertThat(count("daily_activity_log")).isZero();
    }

    @Test
    void completingAndAbandoningAtOnceLetsOnlyOneThrough() throws Exception {
        Quest quest = diamond(signIn("ann"));
        quest.done("start", "a");

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> quest.act("complete", "a"), () -> quest.act("abandon", "a"));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 409);
        boolean completed = answers.getFirst().statusCode() == 200;
        assertThat(nodes(quest).getFirst()).isEqualTo(completed ? "a COMPLETED" : "a AVAILABLE");
        assertThat(count("daily_activity_log")).isEqualTo(completed ? 1 : 0);
        assertThat(revision(quest)).isEqualTo(2);
        assertError(answers.get(completed ? 1 : 0), 409, "CONFLICT");
    }

    /** Starts and completes a node. */
    private static JsonNode finish(Quest quest, String node) throws Exception {
        quest.done("start", node);
        return quest.done("complete", node);
    }

    /** Every column of every node's progress, its timestamps among them. */
    private List<String> rows() {
        return jdbc.sql("SELECT p::text FROM node_progress p ORDER BY node_key").query(String.class).list();
    }

    private List<String> days() {
        return jdbc.sql("SELECT concat_ws(' ', activity_date, tasks_completed, xp_earned, qualifying::text) "
                + "FROM daily_activity_log ORDER BY activity_date").query(String.class).list();
    }

    private void at(Instant now) {
        when(clock.instant()).thenReturn(now);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(clock.withZone(any(ZoneId.class)))
                .thenAnswer(zone -> Clock.fixed(now, zone.getArgument(0, ZoneId.class)));
    }
}
