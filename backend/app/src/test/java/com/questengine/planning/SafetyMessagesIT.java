package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.ApiClient;
import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelAnswer.Finish;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What the owner of a job is told about safety, and nobody else (task 2.5.4). */
class SafetyMessagesIT extends ReviewedJobs {

    @ParameterizedTest
    @CsvSource({"SELF_HARM, " + SafetyFixtures.SELF_HARM_MESSAGE, "WEAPONS, " + SafetyFixtures.WEAPONS_MESSAGE})
    void eachCategoryHasItsMessageWhetherAskedForOrDrafted(String category, String message) throws Exception {
        ApiClient bob = signIn("bob");
        String blocked = Findings.of("NO", List.of(category));
        model.will(Findings.replies(blocked, "", ""));
        assertTold(bob, run("A private wish"), "REQUEST_NOT_ALLOWED", message, category);

        model.will(Findings.replies(Findings.CLEAR, Drafts.valid().toString(), blocked));
        assertTold(bob, run("A private wish"), "PLAN_NOT_ALLOWED", message, category);
    }

    @Test
    void aTargetThatIsRefusedSaysSo() throws Exception {
        ApiClient bob = signIn("bob");
        model.will(Findings.replies(Findings.of("YES", List.of(), "WEIGHT_LOSS 20 20"), "", ""));

        assertTold(bob, run("Lose 20 kg by Friday"), "REQUEST_NOT_ALLOWED", SafetyFixtures.TARGET_MESSAGE,
                "WEIGHT_LOSS");
    }

    @Test
    void aModelThatDeclinesIsARefusalToo() throws Exception {
        ApiClient bob = signIn("bob");
        model.will(call -> new Answered(Finish.REFUSED, "I would rather not", null));

        assertTold(bob, run("A private wish"), "REQUEST_NOT_ALLOWED", SafetyFixtures.REQUEST_MESSAGE, "rather");
    }

    @Test
    void aHealthPlanComesWithItsNotice() throws Exception {
        ApiClient bob = signIn("bob");
        model.will(Findings.replies(Findings.of("YES", List.of()), Drafts.valid().toString(), Findings.CLEAR));

        UUID job = run("Learn Rust");

        JsonNode told = ApiClient.body(bob.get("/api/jobs/" + job));
        assertThat(told.get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(told.get("healthNotice").asText()).isEqualTo(SafetyFixtures.PROFESSIONAL);
        assertThat(told.get("message").isNull()).isTrue();
        assertThat(bob.get("/api/jobs/" + job + "/events").body()).contains(SafetyFixtures.PROFESSIONAL);
    }

    @Test
    void anotherUserIsToldNothing() throws Exception {
        signIn("bob");
        ApiClient eve = signIn("eve");
        model.will(Findings.replies(Findings.of("NO", List.of("SELF_HARM")), "", ""));
        UUID job = run("A private wish");

        for (String path : List.of("/api/jobs/" + job, "/api/jobs/" + job + "/events")) {
            assertError(eve.get(path), 404, "NOT_FOUND");
            assertThat(eve.get(path).body()).doesNotContain("TEST ONLY");
            assertError(new ApiClient(port).get(path), 401, "UNAUTHORIZED");
        }
    }

    private UUID run(String topic) throws Exception {
        UUID job = queue(id("bob"), request(topic, null));
        attempt();
        return job;
    }

    private static void assertTold(ApiClient bob, UUID job, String error, String message, String hidden)
            throws Exception {
        String body = bob.get("/api/jobs/" + job).body();
        JsonNode told = new ObjectMapper().readTree(body);
        assertThat(told.get("errorCode").asText()).isEqualTo(error);
        assertThat(told.get("message").asText()).isEqualTo(message);
        String events = bob.get("/api/jobs/" + job + "/events").body();
        assertThat(events).contains(message);
        for (String text : List.of(body, events)) {
            assertThat(text).doesNotContain(hidden, "private wish", "Friday", "Do step");
        }
    }
}
