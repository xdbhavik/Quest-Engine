package com.questengine.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Two learners on one curated version get different plans from their own answers, without copying the roadmap.
 *
 * <p>The template is made up, so this rehearses the mechanism of release acceptance test 1. It does not pass that
 * test, which needs an approved curated template.
 */
class TwoLearnersIT extends EnrollmentApiTest {

    @Test
    void oneVersionGivesEachLearnerTheirOwnPlan() throws Exception {
        UUID roadmap = curated();
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");
        JsonNode detail = detail(ann, roadmap);
        LocalDate today = LocalDate.now(ZoneId.of("UTC"));
        Map<String, Object> experienced = body(detail, "ADVANCED");
        experienced.put("confirmedNodeKeys", List.of(key(detail, 0)));
        Map<String, Object> busy = body(detail, "BEGINNER");
        busy.putAll(Map.of("dailyMinutes", 10, "targetDate", today.toString(), "language", "fr"));

        String hers = start(ann, roadmap, experienced);
        String his = start(bob, roadmap, busy);

        JsonNode first = read(ann, hers);
        JsonNode second = read(bob, his);
        assertThat(first.get("versionId")).isEqualTo(second.get("versionId"));
        assertThat(first.at("/nodes/0/state").asText()).isEqualTo("CREDITED");
        assertThat(first.at("/nodes/1/state").asText()).isEqualTo("AVAILABLE");
        assertThat(first.at("/nodes/1/resourceFit").asText()).isEqualTo("FITS");
        assertThat(first.at("/pace/requiredMinutes").asInt()).isEqualTo(30);
        assertThat(first.at("/pace/shortfallMinutes").asInt()).isZero();
        assertThat(second.at("/nodes/0/state").asText()).isEqualTo("AVAILABLE");
        assertThat(second.at("/nodes/1/state").asText()).isEqualTo("LOCKED");
        assertThat(second.at("/nodes/1/resourceFit").asText()).isEqualTo("NONE_FIT");
        assertThat(second.at("/pace/requiredMinutes").asInt()).isEqualTo(60);
        assertThat(second.at("/pace/shortfallMinutes").asInt()).isEqualTo(50);
        assertThat(second.at("/pace/finishDate").asText()).isEqualTo(today.plusDays(5).toString());
        assertThat(second.at("/pace/goalsThatFit")).isEmpty();
        assertThat(count("roadmap_versions")).isEqualTo(1);

        // One learner's change leaves the other's plan alone.
        assertThat(bob.patch("/api/enrollments/" + his, Map.of("dailyMinutes", 60)).statusCode()).isEqualTo(200);
        assertThat(read(bob, his).at("/pace/finishDate").asText()).isEqualTo(today.toString());
        assertThat(read(ann, hers)).isEqualTo(first);
    }

    @Test
    void theirDailyQueuesDifferStayWithinBudgetAndDoNotAffectEachOther() throws Exception {
        UUID roadmap = branching();
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");
        assertThat(ann.patch("/api/me", Map.of("dailyBudgetMinutes", 90)).statusCode()).isEqualTo(200);
        assertThat(bob.patch("/api/me", Map.of("dailyBudgetMinutes", 40)).statusCode()).isEqualTo(200);
        JsonNode detail = detail(ann, roadmap);
        Map<String, String> keys = new HashMap<>();
        detail.at("/latestVersion/nodes")
                .forEach(node -> keys.put(node.get("title").asText().replace("Step ", ""), node.get("key").asText()));
        LocalDate today = LocalDate.now(ZoneId.of("UTC"));
        Map<String, Object> experienced = body(detail, "ADVANCED");
        experienced.putAll(Map.of("confirmedNodeKeys", List.of(keys.get("basics")), "dailyMinutes", 90,
                "targetDate", today.plusDays(30).toString()));
        Map<String, Object> busy = body(detail, "BEGINNER");
        busy.putAll(Map.of("dailyMinutes", 40, "targetDate", today.plusDays(3).toString(), "freeOnly", true,
                "language", "fr"));

        String hers = start(ann, roadmap, experienced);
        String his = start(bob, roadmap, busy);

        assertThat(read(ann, hers).get("versionId")).isEqualTo(read(bob, his).get("versionId"));
        assertThat(goals(read(ann, hers))).containsExactly(keys.get("project")).isEqualTo(goals(read(bob, his)));
        assertThat(count("roadmap_versions")).isEqualTo(1);
        assertThat(queued(ann, hers, 90)).containsExactlyInAnyOrder(keys.get("practice"), keys.get("tools"));
        assertThat(queued(bob, his, 40)).containsExactlyInAnyOrder(keys.get("basics"), keys.get("tools"));

        // What one does changes nothing of the other's, plan or queue.
        JsonNode hisPlan = read(bob, his);
        JsonNode hisQueue = daily(bob);
        String practice = "/api/enrollments/" + hers + "/nodes/" + keys.get("practice");
        assertThat(ann.post(practice + "/start", null).statusCode()).isEqualTo(200);
        assertThat(ann.post(practice + "/complete", null).statusCode()).isEqualTo(200);
        assertThat(read(bob, his)).isEqualTo(hisPlan);
        assertThat(daily(bob)).isEqualTo(hisQueue);

        JsonNode herPlan = read(ann, hers);
        JsonNode herQueue = daily(ann);
        assertThat(bob.post("/api/enrollments/" + his + "/nodes/" + keys.get("basics") + "/start", null)
                .statusCode()).isEqualTo(200);
        assertThat(read(ann, hers)).isEqualTo(herPlan);
        assertThat(daily(ann)).isEqualTo(herQueue);

        // Neither can see the other's.
        assertThat(ann.get("/api/enrollments/" + his).statusCode()).isEqualTo(404);
        assertThat(bob.get("/api/enrollments/" + hers + "/daily").statusCode()).isEqualTo(404);
    }

    /**
     * The nodes in a learner's queue, after checking that there are some, that together they fit the budget, and that
     * each is an open node of that learner's own enrollment, so neither locked, completed nor credited.
     */
    private static List<String> queued(ApiClient client, String enrollment, int budget) throws Exception {
        Map<String, String> states = new HashMap<>();
        read(client, enrollment).get("nodes")
                .forEach(node -> states.put(node.get("key").asText(), node.get("state").asText()));
        JsonNode queue = daily(client);
        assertThat(queue.get("budgetMinutes").asInt()).isEqualTo(budget);
        assertThat(queue.get("items")).isNotEmpty();
        List<String> keys = new ArrayList<>();
        int minutes = 0;
        for (JsonNode item : queue.get("items")) {
            assertThat(item.get("enrollmentId").asText()).isEqualTo(enrollment);
            assertThat(states.get(item.get("nodeKey").asText())).isIn("AVAILABLE", "IN_PROGRESS");
            assertThat(item.get("minutes").asInt()).isPositive();
            minutes += item.get("minutes").asInt();
            keys.add(item.get("nodeKey").asText());
        }
        assertThat(minutes).isLessThanOrEqualTo(budget);
        return keys;
    }

    private static JsonNode daily(ApiClient client) throws Exception {
        HttpResponse<String> response = client.get("/api/me/daily");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return ApiClient.body(response);
    }

    private static List<String> goals(JsonNode enrollment) {
        List<String> goals = new ArrayList<>();
        enrollment.get("nodes").forEach(node -> {
            if (node.get("requiredGoal").asBoolean()) {
                goals.add(node.get("key").asText());
            }
        });
        return goals;
    }
}
