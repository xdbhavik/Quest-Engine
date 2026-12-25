package com.questengine.progress;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** GET /api/me/daily against real PostgreSQL (tasks 1.10.1 to 1.10.6). */
class DailyIT extends ProgressApiTest {

    @MockitoSpyBean
    private ProgressRepository progress;

    @Test
    void aLearnerWithNoEnrollmentHasNoEligibleWork() throws Exception {
        JsonNode queue = daily(signIn("ann"));

        assertThat(queue.fieldNames()).toIterable().containsExactlyInAnyOrder("date", "budgetMinutes",
                "spentMinutes", "remainingMinutes", "items", "emptyReason");
        assertThat(queue.get("date").asText()).isEqualTo(LocalDate.now(ZoneId.of("UTC")).toString());
        assertThat(queue.get("budgetMinutes").asInt()).isEqualTo(60);
        assertThat(queue.get("spentMinutes").asInt()).isZero();
        assertThat(queue.get("remainingMinutes").asInt()).isEqualTo(60);
        assertThat(queue.get("items")).isEmpty();
        assertThat(queue.get("emptyReason").asText()).isEqualTo("NO_ELIGIBLE_WORK");
    }

    @Test
    void anAnonymousCallerIsRefused() throws Exception {
        assertError(new ApiClient(port).get("/api/me/daily"), 401, "UNAUTHORIZED");
    }

    @Test
    void theLongerPathComesFirstAndAStartedNodeMovesUp() throws Exception {
        // a (20) leads to the goal c (40), and b (20) to the goal d (30): a shorter path.
        Quest quest = quest(signIn("ann"), List.of(new Step("a", 20, false), new Step("b", 20, false),
                new Step("c", 40, true), new Step("d", 30, true)), "a>c", "b>d");

        JsonNode queue = daily(quest.client());

        assertThat(sessions(queue)).containsExactly("a 20", "b 20");
        assertThat(queue.get("emptyReason").isNull()).isTrue();
        JsonNode first = queue.at("/items/0");
        assertThat(first.get("enrollmentId").asText()).isEqualTo(quest.id());
        assertThat(first.get("roadmapId").asText()).isEqualTo(quest.roadmap().toString());
        assertThat(first.get("roadmapTitle").asText()).isEqualTo("Mine");
        assertThat(first.get("nodeKey").asText()).isEqualTo(quest.keys().get("a"));
        assertThat(first.get("state").asText()).isEqualTo("AVAILABLE");
        assertThat(first.get("prerequisiteReopened").asBoolean()).isFalse();
        assertThat(first.get("estimatedMinutes").asInt()).isEqualTo(20);
        assertThat(first.get("remainingMinutes").asInt()).isEqualTo(20);

        quest.done("start", "b");

        // 3 x 5/6 + 1 for b passes 3 x 1 for a.
        assertThat(sessions(daily(quest.client()))).containsExactly("b 20", "a 20");
    }

    @Test
    void theSameDataAlwaysGivesTheSameQueue() throws Exception {
        ApiClient ann = signIn("ann");
        for (int i = 0; i < 3; i++) {
            quest(ann, List.of(new Step("a", 10, true), new Step("b", 10, true)));
        }

        JsonNode queue = daily(ann);

        assertThat(queue.get("items")).hasSize(6);
        assertThat(daily(ann)).isEqualTo(queue);
    }

    @Test
    void oneAccountBudgetIsSharedAndTheEnrollmentMinutesOnlyChangeUrgency() throws Exception {
        ApiClient ann = signIn("ann");
        budget(ann, 45);
        quest(ann, List.of(new Step("a", 30, true)));
        Quest second = quest(ann, List.of(new Step("b", 30, true)));
        patch(ann, second, Map.of("dailyMinutes", 5));

        JsonNode queue = daily(ann);

        assertThat(queue.get("budgetMinutes").asInt()).isEqualTo(45);
        assertThat(queue.get("items")).hasSize(2);
        assertThat(queue.at("/items/0/minutes").asInt()).isEqualTo(30);
        assertThat(queue.at("/items/0/partial").asBoolean()).isFalse();
        assertThat(queue.at("/items/1/minutes").asInt()).isEqualTo(15);
        assertThat(queue.at("/items/1/partial").asBoolean()).isTrue();
        assertThat(queue.at("/items/1/remainingMinutes").asInt()).isEqualTo(30);
    }

    @Test
    void aPressingTargetDateLiftsItsEnrollment() throws Exception {
        ApiClient ann = signIn("ann");
        quest(ann, List.of(new Step("short", 10, true)));
        Quest late = quest(ann, List.of(new Step("long", 50, true)));
        assertThat(sessions(daily(ann))).containsExactly("short 10", "long 50");

        patch(ann, late, Map.of("targetDate", LocalDate.now(ZoneId.of("UTC")).toString(), "dailyMinutes", 10));

        assertThat(sessions(daily(ann))).containsExactly("long 50", "short 10");
    }

    @Test
    void aPartialSessionIsListedLastAndWritesNothing() throws Exception {
        ApiClient ann = signIn("ann");
        Quest quest = quest(ann, List.of(new Step("big", 90, true), new Step("bigger", 100, false),
                new Step("small", 25, false)), "bigger>big", "small>big");

        JsonNode queue = daily(ann);

        assertThat(sessions(queue)).containsExactly("small 25", "bigger 35 partial");
        assertThat(revision(quest)).isZero();
        assertThat(nodes(quest)).containsExactly("big LOCKED", "bigger AVAILABLE", "small AVAILABLE");
        assertThat(daily(ann)).isEqualTo(queue);
    }

    @Test
    void workDoneTodayUsesTheBudgetAndAFinishedBudgetIsItsOwnEmptyState() throws Exception {
        ApiClient ann = signIn("ann");
        budget(ann, 50);
        Quest quest = quest(ann, List.of(new Step("a", 30, false), new Step("b", 30, true)), "a>b");
        Quest other = quest(ann, List.of(new Step("c", 30, true)));

        finish(quest, "a");

        JsonNode queue = daily(ann);
        assertThat(queue.get("spentMinutes").asInt()).isEqualTo(30);
        assertThat(queue.get("remainingMinutes").asInt()).isEqualTo(20);
        assertThat(queue.get("items")).hasSize(1);
        assertThat(queue.at("/items/0/partial").asBoolean()).isTrue();

        finish(other, "c");

        // Both enrollments count, the completed one too, and nothing goes below 0.
        JsonNode spent = daily(ann);
        assertThat(spent.get("spentMinutes").asInt()).isEqualTo(60);
        assertThat(spent.get("remainingMinutes").asInt()).isZero();
        assertThat(spent.get("items")).isEmpty();
        assertThat(spent.get("emptyReason").asText()).isEqualTo("BUDGET_SPENT");

        patch(ann, quest, Map.of("status", "ABANDONED"));
        JsonNode nothing = daily(ann);
        assertThat(nothing.get("spentMinutes").asInt()).isEqualTo(60);
        // No eligible work is said before a spent budget.
        assertThat(nothing.get("emptyReason").asText()).isEqualTo("NO_ELIGIBLE_WORK");
    }

    @Test
    void tickedItemsUseTheBudgetOnceAndReopeningGivesNothingBack() throws Exception {
        ApiClient ann = signIn("ann");
        Quest quest = quest(ann, List.of(new Step("a", 30, true, List.of(10, 5))));
        tick(quest, "a1", true);

        JsonNode ticked = daily(ann);
        assertThat(ticked.get("spentMinutes").asInt()).isEqualTo(10);
        assertThat(ticked.at("/items/0/remainingMinutes").asInt()).isEqualTo(20);

        tick(quest, "a1", false);
        JsonNode unticked = daily(ann);
        assertThat(unticked.get("spentMinutes").asInt()).isEqualTo(10);
        assertThat(unticked.at("/items/0/remainingMinutes").asInt()).isEqualTo(30);

        tick(quest, "a1", true);
        finish(quest, "a");
        assertThat(daily(ann).get("spentMinutes").asInt()).isEqualTo(30);

        quest.done("reopen", "a");
        JsonNode reopened = daily(ann);
        assertThat(reopened.get("spentMinutes").asInt()).isEqualTo(30);
        assertThat(reopened.at("/items/0/remainingMinutes").asInt()).isEqualTo(20);
    }

    @Test
    void workCountedOnAnEarlierDayIsNotSpentToday() throws Exception {
        ApiClient ann = signIn("ann");
        Quest quest = quest(ann, List.of(new Step("a", 30, false, List.of(10)), new Step("b", 30, true)), "a>b");
        tick(quest, "a1", true);
        jdbc.sql("UPDATE checklist_progress SET counted_on = counted_on - 1").update();

        assertThat(daily(ann).get("spentMinutes").asInt()).isZero();

        finish(quest, "a");

        assertThat(daily(ann).get("spentMinutes").asInt()).isEqualTo(20);
        jdbc.sql("UPDATE node_progress SET counted_on = counted_on - 1").update();
        assertThat(daily(ann).get("spentMinutes").asInt()).isZero();
    }

    @Test
    void onlyOpenNodesOfActiveEnrollmentsAreQueuedAndAFlaggedStartedOneStays() throws Exception {
        ApiClient ann = signIn("ann");
        budget(ann, 600);
        Quest quest = quest(ann, List.of(new Step("a", 30, false), new Step("b", 20, true), new Step("c", 10, true)),
                "a>b", "a>c");
        Quest paused = quest(ann, List.of(new Step("p", 10, true)));
        jdbc.sql("UPDATE enrollments SET status = 'PAUSED' WHERE id = ?::uuid").param(paused.id()).update();
        assertThat(sessions(daily(ann))).containsExactly("a 30");

        finish(quest, "a");
        quest.done("start", "b");
        quest.done("reopen", "a");

        JsonNode queue = daily(ann);
        assertThat(sessions(queue)).containsExactlyInAnyOrder("a 30", "b 20");
        queue.get("items").forEach(item -> assertThat(item.get("prerequisiteReopened").asBoolean())
                .isEqualTo(item.get("title").asText().equals("b")));
    }

    @Test
    void creditedNodesAreNotQueued() throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = curated();
        JsonNode detail = detail(ann, roadmap);
        Map<String, Object> placed = body(detail, "ADVANCED");
        placed.put("confirmedNodeKeys", List.of(key(detail, 0)));
        start(ann, roadmap, placed);

        JsonNode queue = daily(ann);

        assertThat(queue.get("items")).extracting(item -> item.get("nodeKey").asText())
                .containsExactly(key(detail, 1));
    }

    @Test
    void anotherLearnersWorkIsNeitherQueuedNorCounted() throws Exception {
        ApiClient ann = signIn("ann");
        Quest hers = quest(ann, List.of(new Step("a", 30, true)));
        ApiClient bob = signIn("bob");
        finish(hers, "a");

        JsonNode queue = daily(bob);

        assertThat(queue.get("spentMinutes").asInt()).isZero();
        assertThat(queue.get("emptyReason").asText()).isEqualTo("NO_ELIGIBLE_WORK");
    }

    @Test
    void theDateIsTheLearnersOwn() throws Exception {
        ApiClient ann = signIn("ann");
        // These two are 25 hours apart, so their dates always differ.
        for (String zone : List.of("Pacific/Kiritimati", "Pacific/Pago_Pago")) {
            assertThat(ann.patch("/api/me", Map.of("timezone", zone)).statusCode()).isEqualTo(200);

            assertThat(daily(ann).get("date").asText()).isEqualTo(LocalDate.now(ZoneId.of(zone)).toString());
        }
    }

    @Test
    void anEnrollmentsViewIsItsPartOfTheSameQueue() throws Exception {
        ApiClient ann = signIn("ann");
        budget(ann, 45);
        Quest first = quest(ann, List.of(new Step("a", 30, true)));
        Quest second = quest(ann, List.of(new Step("b", 40, true)));

        JsonNode all = daily(ann);
        JsonNode one = daily(ann, first.id());
        JsonNode two = daily(ann, second.id());

        assertThat(sessions(all)).containsExactly("a 30", "b 15 partial");
        assertThat(one.get("items")).containsExactly(all.at("/items/0"));
        assertThat(two.get("items")).containsExactly(all.at("/items/1"));
        for (String field : List.of("date", "budgetMinutes", "spentMinutes", "remainingMinutes")) {
            assertThat(one.get(field)).isEqualTo(all.get(field));
        }
        assertThat(one.get("emptyReason").isNull()).isTrue();
    }

    @Test
    void anEnrollmentsViewSaysWhyItIsEmpty() throws Exception {
        ApiClient ann = signIn("ann");
        budget(ann, 30);
        Quest first = quest(ann, List.of(new Step("a", 30, true)));
        Quest second = quest(ann, List.of(new Step("b", 40, true)));

        // All 30 minutes go to a.
        assertThat(daily(ann, second.id()).get("emptyReason").asText()).isEqualTo("NOT_IN_TODAYS_QUEUE");

        finish(first, "a");
        assertThat(daily(ann, second.id()).get("emptyReason").asText()).isEqualTo("BUDGET_SPENT");
        assertThat(daily(ann, first.id()).get("emptyReason").asText()).isEqualTo("NO_ELIGIBLE_WORK");

        patch(ann, second, Map.of("status", "ABANDONED"));
        assertThat(daily(ann, second.id()).get("emptyReason").asText()).isEqualTo("NO_ELIGIBLE_WORK");
    }

    @Test
    void anotherLearnersEnrollmentAndAMissingOneAreNotFound() throws Exception {
        ApiClient ann = signIn("ann");
        Quest hers = quest(ann, List.of(new Step("a", 30, true)));
        ApiClient bob = signIn("bob");

        assertError(bob.get("/api/enrollments/" + hers.id() + "/daily"), 404, "NOT_FOUND");
        assertError(ann.get("/api/enrollments/" + UUID.randomUUID() + "/daily"), 404, "NOT_FOUND");
        assertError(new ApiClient(port).get("/api/enrollments/" + hers.id() + "/daily"), 401, "UNAUTHORIZED");
    }

    @Test
    void aCompletionCommittedDuringTheReadIsNotSeenByIt() throws Exception {
        ApiClient ann = signIn("ann");
        Quest quest = quest(ann, List.of(new Step("a", 30, true)));
        quest.done("start", "a");
        JsonNode before = daily(ann);
        AtomicBoolean completed = new AtomicBoolean();
        // The nodes are already read. The completion is another request, so it commits on another connection.
        doAnswer(invocation -> {
            if (completed.compareAndSet(false, true)) {
                quest.done("complete", "a");
            }
            return invocation.callRealMethod();
        }).when(progress).countedOn(any(), any());

        JsonNode during = daily(ann);

        assertThat(completed).isTrue();
        assertThat(during).isEqualTo(before);
        assertThat(daily(ann).get("spentMinutes").asInt()).isEqualTo(30);
    }

    private static JsonNode daily(ApiClient client, String enrollment) throws Exception {
        HttpResponse<String> response = client.get("/api/enrollments/" + enrollment + "/daily");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return ApiClient.body(response);
    }

    static JsonNode daily(ApiClient client) throws Exception {
        HttpResponse<String> response = client.get("/api/me/daily");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return ApiClient.body(response);
    }

    /** Each item as its title and minutes, in the queue's order. */
    static List<String> sessions(JsonNode queue) {
        List<String> sessions = new ArrayList<>();
        queue.get("items").forEach(item -> sessions.add(item.get("title").asText() + " " + item.get("minutes").asInt()
                + (item.get("partial").asBoolean() ? " partial" : "")));
        return sessions;
    }

    private static void budget(ApiClient client, int minutes) throws Exception {
        assertThat(client.patch("/api/me", Map.of("dailyBudgetMinutes", minutes)).statusCode()).isEqualTo(200);
    }

    private static void patch(ApiClient client, Quest quest, Map<String, Object> change) throws Exception {
        HttpResponse<String> response = client.patch("/api/enrollments/" + quest.id(), change);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    }

    private static void tick(Quest quest, String item, boolean done) throws Exception {
        HttpResponse<String> response = quest.client().put(
                "/api/enrollments/" + quest.id() + "/checklist/" + quest.keys().get(item), Map.of("done", done));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    }

    private static void finish(Quest quest, String node) throws Exception {
        quest.done("start", node);
        quest.done("complete", node);
    }
}
