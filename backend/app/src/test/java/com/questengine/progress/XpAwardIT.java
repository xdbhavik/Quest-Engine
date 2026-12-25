package com.questengine.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The XP that completing nodes earns, over HTTP against real PostgreSQL (task 1.9.2). */
class XpAwardIT extends ProgressApiTest {

    @Test
    void aNodeEarnsItsPinnedValueIntoTheLedgerTheTotalAndTheDay() throws Exception {
        Quest quest = quest(signIn("ann"), List.of(new Step("a", 60, false), new Step("b", 4, false), goal("c")),
                "a>c", "b>c");

        finish(quest, "a");
        finish(quest, "b");

        assertThat(ledger()).containsExactly("NODE a 12", "NODE b 5");
        assertThat(total()).isEqualTo(17);
        assertThat(earnedToday()).isEqualTo(17);
    }

    @Test
    void completingAgainAndReopeningEarnNothingMoreAndTakeNothingBack() throws Exception {
        Quest quest = diamond(signIn("ann"));
        finish(quest, "a");

        quest.done("complete", "a");
        quest.done("reopen", "a");

        assertThat(total()).isEqualTo(6);

        finish(quest, "a");

        assertThat(ledger()).containsExactly("NODE a 6");
        assertThat(total()).isEqualTo(6);
        assertThat(earnedToday()).isEqualTo(6);
    }

    @Test
    void aCreditedNodeEarnsNothing() throws Exception {
        ApiClient ann = signIn("ann");
        UUID roadmap = curated();
        JsonNode detail = detail(ann, roadmap);
        Map<String, Object> placed = body(detail, "ADVANCED");
        placed.put("confirmedNodeKeys", List.of(key(detail, 0)));
        String path = "/api/enrollments/" + start(ann, roadmap, placed) + "/nodes/" + key(detail, 1);
        assertThat(total()).isZero();
        assertThat(count("xp_ledger")).isZero();

        assertThat(ann.post(path + "/start", null).statusCode()).isEqualTo(200);
        assertThat(ann.post(path + "/complete", null).statusCode()).isEqualTo(200);

        assertThat(jdbc.sql("SELECT node_key::text FROM xp_ledger WHERE reason = 'NODE'").query(String.class).list())
                .containsExactly(key(detail, 1));
    }

    /** A node completed before XP existed has a counted date and no award. There is no backfill. */
    @Test
    void aNodeCountedBeforeTheLedgerEarnsNothing() throws Exception {
        Quest quest = diamond(signIn("ann"));
        quest.done("start", "a");
        jdbc.sql("UPDATE node_progress SET counted_on = DATE '2026-01-01' WHERE node_key = ?::uuid")
                .param(quest.keys().get("a")).update();

        quest.done("complete", "a");

        assertThat(count("xp_ledger")).isZero();
        assertThat(total()).isZero();
    }

    @Test
    void aNewEnrollmentInTheSameRoadmapEarnsAgain() throws Exception {
        ApiClient ann = signIn("ann");
        Quest first = diamond(ann);
        finish(first, "a");
        assertThat(ann.patch("/api/enrollments/" + first.id(), Map.of("status", "ABANDONED")).statusCode())
                .isEqualTo(200);

        finish(enrolled(ann, first.roadmap()), "a");

        assertThat(ledger()).containsExactly("NODE a 6", "NODE a 6");
        assertThat(total()).isEqualTo(12);
    }

    @Test
    void twoEnrollmentsCompletedAtOnceBothReachTheTotal() throws Exception {
        ApiClient ann = signIn("ann");
        Quest first = diamond(ann);
        Quest second = diamond(ann);
        first.done("start", "a");
        second.done("start", "a");

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> first.act("complete", "a"), () -> second.act("complete", "a"));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(200, 200);
        assertThat(total()).isEqualTo(12);
    }

    @Test
    void completingAndReopeningAtOnceKeepTheTotalEqualToTheLedger() throws Exception {
        Quest quest = diamond(signIn("ann"));
        finish(quest, "a");
        quest.done("start", "b");

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> quest.act("complete", "b"), () -> quest.act("reopen", "a"));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(200, 200);
        assertThat(ledger()).containsExactly("NODE a 6", "NODE b 6");
        assertThat(total()).isEqualTo(12);
    }

    @Test
    void aProfileChangeAtTheSameTimeLosesNeitherChange() throws Exception {
        ApiClient ann = signIn("ann");
        Quest quest = diamond(ann);
        quest.done("start", "a");

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> quest.act("complete", "a"),
                () -> ann.patch("/api/me", Map.of("dailyBudgetMinutes", 45)));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(200, 200);
        assertThat(total()).isEqualTo(6);
        assertThat(jdbc.sql("SELECT daily_budget_minutes FROM users WHERE username = 'ann'").query(Integer.class)
                .single()).isEqualTo(45);
    }

    /** Starts and completes a node. */
    private static void finish(Quest quest, String node) throws Exception {
        quest.done("start", node);
        quest.done("complete", node);
    }

    /** Each award as its reason, the title of the node that earned it and the amount. */
    private List<String> ledger() {
        return jdbc.sql("SELECT concat_ws(' ', x.reason, n.title, x.amount) FROM xp_ledger x "
                + "JOIN enrollments e ON e.id = x.enrollment_id "
                + "JOIN nodes n ON n.version_id = e.version_id AND n.node_key = x.node_key "
                + "ORDER BY x.reason, n.title").query(String.class).list();
    }

    private long total() {
        return jdbc.sql("SELECT total_xp FROM users WHERE username = 'ann'").query(Long.class).single();
    }

    private int earnedToday() {
        return jdbc.sql("SELECT coalesce(sum(xp_earned), 0) FROM daily_activity_log").query(Integer.class).single();
    }
}
