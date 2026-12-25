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
import org.junit.jupiter.params.provider.ValueSource;

/** PUT /api/enrollments/{id}/checklist/{itemId} against real PostgreSQL. */
class ChecklistIT extends ProgressApiTest {

    @Test
    void anItemIsTickedAndClearedAndEachRealChangeRaisesTheRevision() throws Exception {
        Quest quest = lists(signIn("ann"));

        JsonNode ticked = done(quest, "a2", true);

        assertThat(ticked.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("itemKey", "nodeKey", "done", "progressRevision");
        assertThat(ticked.get("itemKey").asText()).isEqualTo(quest.keys().get("a2"));
        assertThat(ticked.get("nodeKey").asText()).isEqualTo(quest.keys().get("a"));
        assertThat(ticked.get("done").asBoolean()).isTrue();
        assertThat(ticked.get("progressRevision").asLong()).isEqualTo(1);
        assertThat(rows()).containsExactly("true true");

        assertThat(done(quest, "a2", false).get("progressRevision").asLong()).isEqualTo(2);
        assertThat(rows()).containsExactly("false true");
    }

    @Test
    void aTickedItemReducesTheWorkThePaceStillExpects() throws Exception {
        Quest quest = lists(signIn("ann"));
        long before = read(quest.client(), quest.id()).at("/pace/requiredMinutes").asLong();

        done(quest, "a2", true);

        assertThat(read(quest.client(), quest.id()).at("/pace/requiredMinutes").asLong()).isEqualTo(before - 5);
    }

    @Test
    void settingTheSameValueWritesNothing() throws Exception {
        Quest quest = lists(signIn("ann"));
        assertThat(done(quest, "a1", false).get("progressRevision").asLong()).isZero();
        assertThat(count("checklist_progress")).isZero();

        done(quest, "a1", true);
        String before = stamps();

        assertThat(done(quest, "a1", true).get("progressRevision").asLong()).isEqualTo(1);
        assertThat(stamps()).isEqualTo(before);
    }

    @Test
    void onlyTheFirstTickOfAFiveMinuteItemQualifiesADayAndNoTaskIsCounted() throws Exception {
        Quest quest = lists(signIn("ann"));
        done(quest, "a1", true);
        assertThat(count("daily_activity_log")).isZero();

        done(quest, "a2", true);
        assertThat(days()).containsExactly("0 true");

        // As if that had been yesterday: ticking it again records nothing for today.
        jdbc.sql("UPDATE daily_activity_log SET activity_date = activity_date - 1").update();
        jdbc.sql("UPDATE checklist_progress SET counted_on = counted_on - 1").update();
        done(quest, "a2", false);
        done(quest, "a2", true);
        assertThat(days()).containsExactly("0 true");
    }

    @ParameterizedTest
    @ValueSource(strings = {"AVAILABLE", "IN_PROGRESS", "COMPLETED"})
    void anItemOnAnUnlockedNodeCanBeTicked(String state) throws Exception {
        Quest quest = lists(signIn("ann"));
        set(quest, "a", NodeState.valueOf(state));

        done(quest, "a1", true);

        assertThat(nodes(quest).getFirst()).isEqualTo("a " + state);
    }

    @Test
    void anItemCanBeTickedOnACompletedEnrollment() throws Exception {
        Quest quest = lists(signIn("ann"));
        jdbc.sql("UPDATE enrollments SET status = 'COMPLETED'").update();

        assertThat(done(quest, "a2", true).get("progressRevision").asLong()).isEqualTo(1);

        assertThat(rows()).containsExactly("true true");
        assertThat(read(quest.client(), quest.id()).get("status").asText()).isEqualTo("COMPLETED");
    }

    @Test
    void anItemOnALockedNodeIsRefused() throws Exception {
        Quest quest = lists(signIn("ann"));

        JsonNode error = assertError(put(quest.client(), quest.id(), quest.keys().get("b1"), true), 409,
                "CONFLICT");

        assertThat(error.at("/details/state").asText()).isEqualTo("LOCKED");
        assertThat(count("checklist_progress")).isZero();
        assertThat(revision(quest)).isZero();
    }

    @Test
    void anItemOnACreditedNodeIsRefused() throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = curated();
        JsonNode detail = detail(ann, roadmap);
        Map<String, Object> placed = body(detail, "ADVANCED");
        placed.put("confirmedNodeKeys", List.of(key(detail, 0)));
        String id = start(ann, roadmap, placed);

        JsonNode error = assertError(
                put(ann, id, detail.at("/latestVersion/nodes/0/checklist/0/key").asText(), true), 409, "CONFLICT");

        assertThat(error.at("/details/state").asText()).isEqualTo("CREDITED");
        assertThat(count("checklist_progress")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ABANDONED", "PAUSED"})
    void anEnrollmentThatIsNotLiveNamesItsStatus(String status) throws Exception {
        Quest quest = lists(signIn("ann"));
        jdbc.sql("UPDATE enrollments SET status = ?").param(status).update();

        JsonNode error = assertError(put(quest.client(), quest.id(), quest.keys().get("a1"), true), 409,
                "CONFLICT");

        assertThat(error.at("/details/status").asText()).isEqualTo(status);
        assertThat(count("checklist_progress")).isZero();
    }

    @Test
    void onlyTheOwnerWithACsrfTokenAndAValidBodyCanSetAnItem() throws Exception {
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");
        Quest quest = lists(ann);
        Quest other = lists(bob);
        String item = quest.keys().get("a1");
        String path = "/api/enrollments/" + quest.id() + "/checklist/" + item;

        assertError(put(bob, quest.id(), item, true), 404, "NOT_FOUND");
        assertError(put(ann, UUID.randomUUID().toString(), item, true), 404, "NOT_FOUND");
        assertError(put(ann, quest.id(), other.keys().get("a1"), true), 404, "NOT_FOUND");
        assertError(put(new ApiClient(port), quest.id(), item, true), 401, "UNAUTHORIZED");
        assertError(ann.send("PUT", path, "{\"done\":true}", Map.of("Content-Type", "application/json")), 403,
                "FORBIDDEN");
        assertThat(ann.put(path, Map.of()).statusCode()).isEqualTo(400);
        assertThat(ann.put(path, Map.of("done", true, "more", 1)).statusCode()).isEqualTo(400);
        assertThat(count("checklist_progress")).isZero();
        assertThat(revision(quest)).isZero();
    }

    @Test
    void twoTicksAtOnceHaveOneEffect() throws Exception {
        Quest quest = lists(signIn("ann"));
        String item = quest.keys().get("a2");

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> put(quest.client(), quest.id(), item, true),
                () -> put(quest.client(), quest.id(), item, true));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(200, 200);
        assertThat(revision(quest)).isEqualTo(1);
        assertThat(count("checklist_progress")).isOne();
    }

    @Test
    void readingTheEnrollmentShowsWhatIsTickedAndWhatIsFlagged() throws Exception {
        Quest quest = lists(signIn("ann"));
        quest.done("start", "a");
        done(quest, "a2", true);
        done(quest, "a1", true);
        done(quest, "a1", false);
        quest.done("complete", "a");
        quest.done("start", "b");
        quest.done("reopen", "a");

        JsonNode nodes = read(quest.client(), quest.id()).get("nodes");

        assertThat(nodes).extracting(node -> node.get("title").asText() + " "
                + node.get("prerequisiteReopened").asBoolean()).containsExactlyInAnyOrder("a false", "b true");
        assertThat(nodes).flatExtracting(node -> node.get("checklist").findParents("done"))
                .extracting(item -> item.get("label").asText() + " " + item.get("estimatedMinutes").asInt() + " "
                        + item.get("done").asBoolean())
                .containsExactlyInAnyOrder("a1 4 false", "a2 5 true", "b1 10 false");
    }

    /** a, with items of 4 and 5 minutes, leads to the goal b, with one. */
    private Quest lists(ApiClient client) throws Exception {
        return quest(client, List.of(new Step("a", 30, false, List.of(4, 5)), new Step("b", 30, true, List.of(10))),
                "a>b");
    }

    private static HttpResponse<String> put(ApiClient client, String enrollment, String item, boolean done)
            throws Exception {
        return client.put("/api/enrollments/" + enrollment + "/checklist/" + item, Map.of("done", done));
    }

    private static JsonNode done(Quest quest, String item, boolean done) throws Exception {
        HttpResponse<String> response = put(quest.client(), quest.id(), quest.keys().get(item), done);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return ApiClient.body(response);
    }

    private List<String> rows() {
        return jdbc.sql("SELECT concat_ws(' ', (done_at IS NOT NULL)::text, (counted_on IS NOT NULL)::text) "
                + "FROM checklist_progress").query(String.class).list();
    }

    private String stamps() {
        return jdbc.sql("SELECT concat_ws(' ', done_at, counted_on, updated_at) FROM checklist_progress")
                .query(String.class).single();
    }

    private List<String> days() {
        return jdbc.sql("SELECT concat_ws(' ', tasks_completed, qualifying::text) FROM daily_activity_log")
                .query(String.class).list();
    }
}
