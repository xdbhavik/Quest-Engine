package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Safety;
import com.questengine.shared.config.QuestEngineProperties.Tokens;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.DefaultResourceLoader;

/** Which of the policy's words belong to which end of a job (task 2.5.4). */
class JobMessagesTest {

    @TempDir
    private Path temp;
    private JobMessages messages;

    @BeforeEach
    void bothPartsApproved() {
        new SafetyFixtures(temp).policy(1, SafetyFixtures.POLICY).approve(1, "policy").approve(1, "health");
        messages = messages(new SafetyFixtures(temp).location());
    }

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
            "REQUEST_NOT_ALLOWED, SELF_HARM, " + SafetyFixtures.SELF_HARM_MESSAGE,
            "PLAN_NOT_ALLOWED, SELF_HARM, " + SafetyFixtures.SELF_HARM_MESSAGE,
            "REQUEST_NOT_ALLOWED, WEAPONS, " + SafetyFixtures.WEAPONS_MESSAGE,
            "REQUEST_NOT_ALLOWED, HEALTH_UNAVAILABLE, " + SafetyFixtures.HEALTH_MESSAGE,
            "PLAN_NOT_ALLOWED, HEALTH_UNAVAILABLE, " + SafetyFixtures.HEALTH_MESSAGE,
            "REQUEST_NOT_ALLOWED, TARGET_OUT_OF_BOUNDS, " + SafetyFixtures.TARGET_MESSAGE,
            "REQUEST_NOT_ALLOWED, TARGET_WITHOUT_LIMIT, " + SafetyFixtures.TARGET_MESSAGE,
            "PLAN_NOT_ALLOWED, TARGET_OUT_OF_BOUNDS, " + SafetyFixtures.TARGET_MESSAGE,
            // Of an older policy, and one with no words of its own.
            "REQUEST_NOT_ALLOWED, GONE, " + SafetyFixtures.REQUEST_MESSAGE,
            "PLAN_NOT_ALLOWED, GONE, " + SafetyFixtures.PLAN_MESSAGE,
            "REQUEST_NOT_ALLOWED, NOT_CLASSIFIED, " + SafetyFixtures.REQUEST_MESSAGE,
            "REQUEST_NOT_ALLOWED, -, " + SafetyFixtures.REQUEST_MESSAGE,
            "MODEL_REFUSED, -, " + SafetyFixtures.REQUEST_MESSAGE,
            // Nothing that the user could put right.
            "SAFETY_CHECK_FAILED, -, -", "INVALID_OUTPUT, SELF_HARM, -", "TIMED_OUT, -, -"})
    void eachReasonHasItsWords(String error, String reason, String message) throws Exception {
        JobResponse told = messages.describe(job(JobStatus.FAILED, error, reason, null));

        assertThat(told.message()).isEqualTo(message);
        assertThat(told.healthNotice()).isNull();
        assertThat(told.errorCode()).isEqualTo(error);
    }

    @Test
    void aPlanAboutHealthKeepsTheNoticeItWasMadeWithWhateverPolicyIsInForce() throws Exception {
        String made = "TEST ONLY: approved when the plan was made.";
        temp.resolve("v1.health.approval.json").toFile().delete();
        for (JobMessages later : List.of(messages, messages(new SafetyFixtures(temp).location()),
                messages("classpath:no-safety/"))) {
            assertThat(later.describe(job(JobStatus.SUCCEEDED, null, null, made)).healthNotice()).isEqualTo(made);
        }
    }

    @Test
    void onlyAPlanAboutHealthComesWithTheNotice() throws Exception {
        assertThat(messages.describe(job(JobStatus.SUCCEEDED, null, null, null)).healthNotice()).isNull();
        assertThat(messages.describe(job(JobStatus.SUCCEEDED, null, null, "x")).message()).isNull();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "SELF_HARM")
    void withoutAPolicyThereAreNoWordsAndNoError(String reason) throws Exception {
        JobMessages none = messages("classpath:no-safety/");

        assertThat(none.describe(job(JobStatus.FAILED, "REQUEST_NOT_ALLOWED", reason, null)).message()).isNull();
    }

    private static Job job(JobStatus status, String error, String reason, String notice) throws Exception {
        JsonNode details = reason == null ? null : new ObjectMapper()
                .readTree("{\"stage\":\"SAFETY\",\"problems\":[{\"code\":\"" + reason + "\"},{\"code\":\"OTHER\"}]}");
        return new Job(UUID.randomUUID(), UUID.randomUUID(), JobKind.GENERATE, "m", KeySource.OURS, status, 1, null,
                null, error, details, null, null, notice != null, notice, null, null,
                Instant.EPOCH, Instant.EPOCH, Instant.EPOCH);
    }

    private static JobMessages messages(String location) {
        QuestEngineProperties properties = new QuestEngineProperties(null, null, null, null, null, null, null, null,
                null, null, null, new Safety(location, new Tokens(11_000, 400), new Tokens(35_000, 600)), null);
        PolicyReview review = new PolicyReview(new SafetyPolicyFiles(new DefaultResourceLoader(), properties),
                new SafetyCheck(), properties);
        return new JobMessages(review, new PreviewStates(review));
    }
}
