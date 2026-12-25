package com.questengine.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

/** What the tests of progress over HTTP share: enrollments on made-up graphs, and the actions on their nodes. */
abstract class ProgressApiTest extends EnrollmentApiTest {

    /**
     * A node of a made-up graph, named by its title.
     *
     * @param items the minutes of each checklist item. The items are named {@code a1}, {@code a2} and so on.
     */
    record Step(String name, int minutes, boolean goal, List<Integer> items, int tier) {

        Step(String name, int minutes, boolean goal) {
            this(name, minutes, goal, List.of());
        }

        Step(String name, int minutes, boolean goal, List<Integer> items) {
            this(name, minutes, goal, items, 1);
        }

        Step inTier(int tier) {
            return new Step(name, minutes, goal, items, tier);
        }

        List<Map<String, Object>> checklist() {
            return IntStream.range(0, items.size())
                    .<Map<String, Object>>mapToObj(i -> Map.of("label", name + (i + 1), "estimatedMinutes",
                            items.get(i)))
                    .toList();
        }
    }

    static Step step(String name) {
        return new Step(name, 30, false);
    }

    static Step goal(String name) {
        return new Step(name, 30, true);
    }

    /** An enrollment and the key of each of its nodes and checklist items by name. */
    record Quest(ApiClient client, UUID roadmap, String id, Map<String, String> keys) {

        HttpResponse<String> act(String action, String node) throws Exception {
            return act(client, action, node);
        }

        HttpResponse<String> act(ApiClient as, String action, String node) throws Exception {
            return as.post("/api/enrollments/" + id + "/nodes/" + keys.get(node) + "/" + action, null);
        }

        JsonNode done(String action, String node) throws Exception {
            HttpResponse<String> response = act(action, node);
            assertThat(response.statusCode()).as(action + " " + node + ": " + response.body()).isEqualTo(200);
            return ApiClient.body(response);
        }
    }

    /** a leads to b and c, which both lead to d, the goal. */
    Quest diamond(ApiClient client) throws Exception {
        return quest(client, List.of(step("a"), step("b"), step("c"), goal("d")), "a>b", "a>c", "b>d", "c>d");
    }

    /** Saves the graph as an own roadmap and enrolls in it. Each edge is written {@code from>to}. */
    Quest quest(ApiClient client, List<Step> steps, String... edges) throws Exception {
        UUID roadmap = create(client);
        Map<String, Object> draft = new HashMap<>();
        draft.put("baseVersionId", null);
        draft.put("nodes", steps.stream()
                .map(step -> Map.of("key", "new:" + step.name(), "title", step.name(), "tier", step.tier(),
                        "estimatedMinutes", step.minutes(), "requiredGoal", step.goal(), "checklist", step.checklist(),
                        "resources", List.of()))
                .toList());
        List<Map<String, String>> links = new ArrayList<>();
        for (String edge : edges) {
            String[] ends = edge.split(">");
            links.add(Map.of("from", "new:" + ends[0], "to", "new:" + ends[1]));
        }
        draft.put("edges", links);
        HttpResponse<String> saved = client.put("/api/roadmaps/" + roadmap + "/draft", draft);
        assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
        return enrolled(client, roadmap);
    }

    Quest enrolled(ApiClient client, UUID roadmap) throws Exception {
        JsonNode detail = detail(client, roadmap);
        Map<String, String> keys = new LinkedHashMap<>();
        detail.at("/latestVersion/nodes")
                .forEach(node -> {
                    keys.put(node.get("title").asText(), node.get("key").asText());
                    node.get("checklist")
                            .forEach(item -> keys.put(item.get("label").asText(), item.get("key").asText()));
                });
        String id = start(client, roadmap, body(detail, "BEGINNER"));
        return new Quest(client, roadmap, id, keys);
    }

    /** Each node of an enrollment as its name and state, by name, with {@code !} if it is flagged. */
    List<String> nodes(Quest quest) throws Exception {
        List<String> nodes = new ArrayList<>();
        Map<String, Boolean> flagged = new HashMap<>();
        jdbc.sql("SELECT node_key, prerequisite_reopened FROM node_progress WHERE enrollment_id = ?::uuid")
                .param(quest.id())
                .query(row -> {
                    flagged.put(row.getString("node_key"), row.getBoolean("prerequisite_reopened"));
                });
        read(quest.client(), quest.id()).get("nodes").forEach(node -> nodes.add(node.get("title").asText() + " "
                + node.get("state").asText() + (flagged.getOrDefault(node.get("key").asText(), false) ? "!" : "")));
        nodes.sort(null);
        return nodes;
    }

    void set(Quest quest, String node, NodeState state) {
        assertThat(jdbc.sql("UPDATE node_progress SET state = ? WHERE enrollment_id = ?::uuid "
                + "AND node_key = ?::uuid")
                .params(state.name(), quest.id(), quest.keys().get(node))
                .update()).isOne();
    }

    long revision(Quest quest) {
        return jdbc.sql("SELECT progress_revision FROM enrollments WHERE id = ?::uuid")
                .param(quest.id()).query(Long.class).single();
    }
}
