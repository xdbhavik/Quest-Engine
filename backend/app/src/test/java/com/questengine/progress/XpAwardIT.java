package com.questengine.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The XP that completing nodes earns, over HTTP against real PostgreSQL (tasks 1.9.2 and 1.9.3). */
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

    @Test
    void theLastNodeOfATierPaysItsBonusOnce() throws Exception {
        Quest quest = quest(signIn("ann"), List.of(step("a"), step("b"), goal("c").inTier(2), goal("d").inTier(2)),
                "a>c", "b>c");

        finish(quest, "a");
        assertThat(total()).isEqualTo(6);
        finish(quest, "b");

        assertThat(ledger()).containsExactly("NODE a 6", "NODE b 6", "TIER b 50");
        assertThat(total()).isEqualTo(62);
        assertThat(earnedToday()).isEqualTo(62);

        quest.done("complete", "b");
        quest.done("reopen", "b");
        finish(quest, "b");

        assertThat(total()).isEqualTo(62);
    }

    @Test
    void theRoadmapPaysWhenItsGoalIsReachedAndOnlyOnce() throws Exception {
        Quest quest = quest(signIn("ann"), List.of(goal("a"), step("b")), "b>a");
        finish(quest, "b");
        quest.done("start", "a");
        quest.done("reopen", "b");

        quest.done("complete", "a");

        // The tier lacks b again, so only the roadmap is finished.
        assertThat(ledger()).containsExactly("NODE a 6", "NODE b 6", "ROADMAP a 200");

        finish(quest, "b");

        assertThat(ledger()).containsExactly("NODE a 6", "NODE b 6", "ROADMAP a 200", "TIER b 50");
        assertThat(total()).isEqualTo(262);
    }

    @Test
    void theLastNodePaysNodeTierAndRoadmapOnce() throws Exception {
        Quest quest = quest(signIn("ann"), List.of(goal("a")));

        finish(quest, "a");
        quest.done("complete", "a");
        quest.done("reopen", "a");
        finish(quest, "a");

        assertThat(ledger()).containsExactly("NODE a 6", "ROADMAP a 200", "TIER a 50");
        assertThat(total()).isEqualTo(256);
        assertThat(earnedToday()).isEqualTo(256);
    }

    @Test
    void aPartlyCreditedTierPaysWhenTheRestIsDoneAndAFullyCreditedOneNever() throws Exception {
        Quest quest = quest(signIn("ann"), List.of(step("a"), step("b").inTier(2), step("c").inTier(2),
                goal("d").inTier(3)), "a>b", "b>d", "c>d");
        credit(quest, "a");
        credit(quest, "b");
        assertThat(count("xp_ledger")).isZero();

        finish(quest, "c");

        assertThat(ledger()).containsExactly("NODE c 6", "TIER c 50");

        finish(quest, "d");

        // Nothing is ever paid for the first tier.
        assertThat(ledger()).containsExactly("NODE c 6", "NODE d 6", "ROADMAP d 200", "TIER c 50", "TIER d 50");
    }

    @Test
    void aRepeatCompletionCanFinishATier() throws Exception {
        Quest quest = quest(signIn("ann"), List.of(step("a"), step("b"), goal("c").inTier(2)),
                "a>c", "b>c");
        finish(quest, "a");
        quest.done("reopen", "a");
        finish(quest, "b");
        assertThat(total()).isEqualTo(12);
        jdbc.sql("DELETE FROM daily_activity_log").update();

        finish(quest, "a");

        assertThat(ledger()).containsExactly("NODE a 6", "NODE b 6", "TIER a 50");
        assertThat(total()).isEqualTo(62);
        // The day gets the XP, but no task and nothing towards a streak.
        assertThat(jdbc.sql("SELECT concat_ws(' ', tasks_completed, xp_earned, qualifying::text) "
                + "FROM daily_activity_log").query(String.class).list()).containsExactly("0 50 false");
    }

    @Test
    void theLastTwoNodesOfATierCompletedAtOncePayOneBonus() throws Exception {
        Quest quest = quest(signIn("ann"), List.of(goal("a"), goal("b")));
        quest.done("start", "a");
        quest.done("start", "b");

        List<HttpResponse<String>> answers = whileLocked("SELECT id FROM users FOR UPDATE", null,
                () -> quest.act("complete", "a"), () -> quest.act("complete", "b"));

        assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(200, 200);
        assertThat(jdbc.sql("SELECT reason FROM xp_ledger ORDER BY reason").query(String.class).list())
                .containsExactly("NODE", "NODE", "ROADMAP", "TIER");
        assertThat(total()).isEqualTo(262);
        assertThat(earnedToday()).isEqualTo(262);
    }

    /** As placement would: no progress row, and a credit. */
    private void credit(Quest quest, String node) {
        jdbc.sql("DELETE FROM node_progress WHERE enrollment_id = ?::uuid AND node_key = ?::uuid")
                .params(quest.id(), quest.keys().get(node)).update();
        jdbc.sql("INSERT INTO placement_credits (enrollment_id, node_key, basis) "
                + "VALUES (?::uuid, ?::uuid, 'SELF_CONFIRMED')")
                .params(quest.id(), quest.keys().get(node)).update();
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
