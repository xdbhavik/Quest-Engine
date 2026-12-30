package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static com.questengine.ApiClient.body;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.ApiClient;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Looking at a plan before it is accepted, over HTTP (task 2.6.2). */
class PreviewIT extends ReviewedJobs {

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    private ApiClient bob;

    @BeforeEach
    void bob() throws Exception {
        bob = signIn("bob");
        model.will(Findings.replies(Findings.CLEAR, Drafts.valid().toString(), Findings.CLEAR));
    }

    @Test
    void theOwnerSeesTheWholePlanAndThatItsLinksAreNotVerified() throws Exception {
        UUID job = preview(new AskedSchedule(null, null));

        JsonNode state = body(bob.get("/api/jobs/" + job));
        assertThat(state.get("previewState").asText()).isEqualTo("OPEN");
        assertThat(state.get("previewExpiresAt").isNull()).isFalse();
        assertThat(state.get("enrollmentId").isNull()).isTrue();

        HttpResponse<String> response = bob.get("/api/jobs/" + job + "/preview");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode plan = body(response);
        assertThat(plan.fieldNames()).toIterable().containsExactlyInAnyOrder("jobId", "source", "expiresAt",
                "roadmapId", "title", "level", "cost", "language", "schedule", "fit", "version", "linksVerified",
                "healthNotice", "disclaimer");
        assertThat(plan.get("title").asText()).isEqualTo("Learn Rust");
        assertThat(plan.get("source").asText()).isEqualTo("GENERATED");
        assertThat(plan.get("level").asText()).isEqualTo("BEGINNER");
        assertThat(plan.get("cost").asText()).isEqualTo("FREE_ONLY");
        assertThat(plan.get("language").asText()).isEqualTo("en");
        assertThat(plan.get("expiresAt")).isEqualTo(state.get("previewExpiresAt"));
        assertThat(plan.at("/version/id")).isEqualTo(state.get("resultVersionId"));
        assertThat(plan.at("/version/nodes")).hasSize(10);
        assertThat(plan.at("/version/edges")).hasSize(9);
        assertThat(plan.at("/version/nodes/0/estimatedMinutes").asInt()).isEqualTo(60);
        assertThat(plan.at("/version/nodes/0/resources/0/url").asText()).startsWith("https://en.wikipedia.org/");
        assertThat(plan.get("linksVerified").asBoolean(true)).isFalse();
        assertThat(plan.get("healthNotice").isNull()).isTrue();
        assertThat(plan.get("disclaimer").isNull()).isTrue();
        // The account's 60 minutes a day, for ten hours of work and no date.
        assertThat(plan.at("/fit/dailyMinutes").asInt()).isEqualTo(60);
        assertThat(plan.at("/fit/requiredMinutes").asInt()).isEqualTo(600);
        assertThat(plan.at("/fit/shortfallMinutes").asInt()).isZero();
        assertThat(plan.at("/fit/finishDate").asText()).isEqualTo(TODAY.plusDays(9).toString());
        assertThat(count("enrollments")).as("looking starts nothing").isZero();
    }

    @Test
    void aPlanThatDoesNotFitTheTimeSaysByHowMuch() throws Exception {
        UUID job = preview(new AskedSchedule(30, TODAY.plusDays(4)));

        JsonNode plan = body(bob.get("/api/jobs/" + job + "/preview"));

        assertThat(plan.at("/schedule/dailyMinutes").asInt()).isEqualTo(30);
        assertThat(plan.at("/schedule/targetDate").asText()).isEqualTo(TODAY.plusDays(4).toString());
        assertThat(plan.at("/fit/availableMinutes").asInt()).isEqualTo(150);
        assertThat(plan.at("/fit/shortfallMinutes").asInt()).isEqualTo(450);
        assertThat(plan.at("/fit/earliestDate").asText()).isEqualTo(TODAY.plusDays(19).toString());
    }

    /** The user asked yesterday for a plan by yesterday. */
    @Test
    void aDateThatHasPassedMeanwhileOnlyShowsThatNothingFits() throws Exception {
        UUID job = preview(new AskedSchedule(60, TODAY.minusDays(1)));

        JsonNode plan = body(bob.get("/api/jobs/" + job + "/preview"));

        assertThat(plan.at("/fit/availableMinutes").asInt()).isZero();
        assertThat(plan.at("/fit/shortfallMinutes").asInt()).isEqualTo(600);
    }

    @Test
    void aPlanAboutHealthIsShownWithItsNoticeAndItsDisclaimer() throws Exception {
        model.will(Findings.replies(Findings.of("YES", List.of()), Drafts.valid().toString(), Findings.CLEAR));
        UUID job = preview(new AskedSchedule(null, null));

        JsonNode plan = body(bob.get("/api/jobs/" + job + "/preview"));

        assertThat(plan.get("healthNotice").asText()).isEqualTo(SafetyFixtures.PROFESSIONAL);
        assertThat(plan.at("/disclaimer/title").asText()).isEqualTo(SafetyFixtures.DISCLAIMER);
        assertThat(plan.at("/disclaimer/text").asText()).isEqualTo("TEST ONLY: disclaimer text.");
        assertThat(plan.at("/version/nodes")).as("the disclaimer is its first step too").hasSize(11);
    }

    @Test
    void anotherUserGetsWhatAMissingJobGets() throws Exception {
        UUID job = preview(new AskedSchedule(null, null));
        ApiClient eve = signIn("eve");

        HttpResponse<String> theirs = eve.get("/api/jobs/" + job + "/preview");

        assertError(theirs, 404, "NOT_FOUND");
        assertThat(eve.get("/api/jobs/" + UUID.randomUUID() + "/preview").body()).isEqualTo(theirs.body());
        assertError(new ApiClient(port).get("/api/jobs/" + job + "/preview"), 401, "UNAUTHORIZED");
        // Also when there is something to tell its owner.
        jdbc.sql("UPDATE generation_jobs SET preview_expires_at = now()").update();
        assertThat(eve.get("/api/jobs/" + job + "/preview").body()).isEqualTo(theirs.body());
    }

    @Test
    void aJobThatIsNotDoneOrFailedHasNoPreview() throws Exception {
        UUID job = queue(id("bob"), request("Learn Rust", null));
        assertUnavailable(job, "NONE");

        model.will(Findings.replies(Findings.of("NO", List.of("WEAPONS")), "", ""));
        attempt();

        assertThat(job(job)).containsEntry("status", "FAILED");
        assertUnavailable(job, "NONE");
    }

    @ParameterizedTest
    @CsvSource({"safety_version = 'safety-v0-older', OUTDATED", "preview_expires_at = now(), EXPIRED"})
    void aPlanThatIsNotOpenShowsNothingOfIt(String change, String state) throws Exception {
        UUID job = preview(new AskedSchedule(null, null));
        jdbc.sql("UPDATE generation_jobs SET " + change).update();

        assertUnavailable(job, state);

        assertThat(body(bob.get("/api/jobs/" + job)).get("previewState").asText()).isEqualTo(state);
        assertThat(count("roadmaps")).as("it is not deleted by looking").isOne();
    }

    /** A plan in the stream would be sent again with every connection. */
    @Test
    void neitherTheJobNorItsStreamHoldsThePlan() throws Exception {
        UUID job = preview(new AskedSchedule(null, null));

        for (String path : List.of("/api/jobs/" + job, "/api/jobs/" + job + "/events")) {
            assertThat(bob.get(path).body()).contains("\"previewState\":\"OPEN\"")
                    .doesNotContain("Step", "Read page", "Learn Rust", "wikipedia");
        }
    }

    private void assertUnavailable(UUID job, String state) throws Exception {
        HttpResponse<String> response = bob.get("/api/jobs/" + job + "/preview");
        assertThat(assertError(response, 409, "PREVIEW_UNAVAILABLE").at("/details/state").asText()).isEqualTo(state);
        assertThat(response.body()).doesNotContain("Step", "Learn Rust", "wikipedia");
    }

    private UUID preview(AskedSchedule schedule) throws Exception {
        ObjectNode input = (ObjectNode) GenerationInput.write(request("Learn Rust", null));
        schedule.write(input);
        UUID job = jobs.submit(id("bob"), JobKind.GENERATE, input, UUID.randomUUID().toString()).job().id();
        attempt();
        assertThat(job(job)).containsEntry("status", "SUCCEEDED");
        return job;
    }
}
