package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Safety;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.DefaultResourceLoader;

/** Which safety policy is in force (tasks 2.5.1 and 2.5.5). Every doubt ends with none, or with none for health. */
class SafetyPolicyFilesTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    private Path temp;

    @Test
    void bothApprovalsPutAllOfItInForce() {
        files().policy(1, SafetyFixtures.POLICY).approve(1, "policy").approve(1, "health");

        assertThat(current()).contains(SafetyFixtures.policy());
        assertThat(current().orElseThrow().health().measures()).hasSize(2);
    }

    @Test
    void thePolicyApprovalAloneLeavesHealthOut() {
        files().policy(1, SafetyFixtures.POLICY).approve(1, "policy");

        assertThat(current()).contains(SafetyFixtures.policy().withoutHealth());
        assertThat(current().orElseThrow().health()).isNull();
    }

    @Test
    void theHealthApprovalAlonePutsNothingInForce() {
        files().policy(1, SafetyFixtures.POLICY).approve(1, "health");

        assertThat(current()).isEmpty();
    }

    @Test
    void aHealthApprovalOfAnotherTextOrOfNothingLeavesHealthOut() {
        files().policy(1, SafetyFixtures.POLICY).approve(1, "policy").approve(1, "health", "0".repeat(64));
        assertThat(current().orElseThrow().health()).isNull();

        files().write("v1.health.approval.json", "{}");
        assertThat(current().orElseThrow().health()).isNull();

        files().policy(2, edited("/health", null)).approve(2, "policy").approve(2, "health");
        assertThat(current().orElseThrow().version()).isEqualTo(2);
        assertThat(current().orElseThrow().health()).isNull();
    }

    @Test
    void noApprovalNoFileOrNoFolderIsNoPolicy() {
        files().policy(1, SafetyFixtures.POLICY);
        assertThat(current()).isEmpty();
        assertThat(current("classpath:no-safety/")).isEmpty();
        assertThat(current(temp.resolve("nowhere").toUri().toString())).isEmpty();

        files().approve(3, "policy", "0".repeat(64));
        assertThat(current()).isEmpty();
    }

    /** Not even an extra space, and the version before is not brought back. */
    @Test
    void anEditVoidsBothApprovals() {
        files().policy(1, SafetyFixtures.POLICY).approve(1, "policy").approve(1, "health")
                .policy(2, SafetyFixtures.POLICY).approve(2, "policy").approve(2, "health")
                .policy(2, SafetyFixtures.POLICY + " ");

        assertThat(current()).isEmpty();
    }

    @Test
    void theNewestApprovedVersionCountsEvenIfItIsBroken() {
        files().policy(2, SafetyFixtures.POLICY).approve(2, "policy")
                .policy(10, SafetyFixtures.POLICY).approve(10, "policy")
                .policy(11, "a draft");
        assertThat(current()).get().extracting(SafetyPolicy::version).isEqualTo(10);

        files().policy(12, "{}").approve(12, "policy");
        assertThat(current()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"v01.policy.approval.json", "v0.policy.approval.json", "v1.approval.json",
            "v1.other.approval.json", "V1.policy.approval.json"})
    void aMisnamedApprovalIsIgnored(String name) throws IOException {
        files().policy(1, SafetyFixtures.POLICY).approve(1, "policy");
        Files.move(temp.resolve("v1.policy.approval.json"), temp.resolve("moved"));
        Files.move(temp.resolve("moved"), temp.resolve(name));

        assertThat(current()).isEmpty();
    }

    @Test
    void aBlankOrMissingFieldIsNoPolicyWhicheverItIs() throws IOException {
        List<String> texts = List.of("/healthDefinition", "/blocked/0/code", "/blocked/1/definition",
                "/blocked/1/message", "/refusals/request", "/refusals/plan", "/refusals/healthUnavailable",
                "/refusals/target", "/health/disclaimer/title", "/health/disclaimer/text",
                "/health/disclaimer/confirm", "/health/professional", "/health/measures/0/code",
                "/health/measures/0/meaning", "/health/measures/1/unit");
        for (String text : texts) {
            for (String broken : new String[] {null, "\"\"", "\"  \"", "\" x\"", "\"a\\nb\"", "\"a\\u202Eb\"", "7",
                    "\"" + "x".repeat(2001) + "\""}) {
                assertNotInForce(edited(text, broken), text + " = " + broken);
            }
        }
        for (String part : List.of("/blocked", "/refusals", "/health/disclaimer", "/health/measures",
                "/health/measures/0/min", "/health/measures/0/max")) {
            assertNotInForce(edited(part, null), part);
        }
        assertThat(in(edited("/healthDefinition", "\"Another text\""))).isPresent();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "/blocked | []",
            "/blocked/1/code | \"SELF_HARM\"",
            "/blocked/1/code | \"self\"",
            "/blocked/1/code | \"HEALTH_UNAVAILABLE\"",
            "/blocked/1/code | \"TARGET_OUT_OF_BOUNDS\"",
            "/blocked/1/more | \"x\"",
            "/health/measures/1/code | \"WEIGHT_LOSS\"",
            "/health/measures/1/code | \"OTHER\"",
            "/health/measures/1/min | 3000.1",
            "/health/measures/1/min | \"1500\"",
            "/health/measures/1/max | 1e999999",
            "/more | 1"})
    void aValueThatIsNotAllowedIsNoPolicy(String at, String value) throws IOException {
        assertNotInForce(edited(at, value), at + " = " + value);
    }

    @Test
    void whatIsNotOneJsonObjectOrIsTooLargeIsNoPolicy() {
        for (String text : List.of("", "null", "[]", "not json", SafetyFixtures.POLICY + "{}",
                SafetyFixtures.POLICY.replaceFirst("\\{", "{\"healthDefinition\": \"twice\","),
                SafetyFixtures.POLICY + " ".repeat(SafetyPolicy.MAX_BYTES))) {
            assertNotInForce(text, text.length() + " characters");
        }
    }

    @Test
    void theEndsOfALimitAreAllowed() {
        SafetyPolicy.Measure energy = SafetyFixtures.policy().health().measures().get(1);

        assertThat(List.of("1500", "1500.0", "3000", "2200.5")).allMatch(value -> allows(energy, value));
        assertThat(List.of("1499.99", "3000.01", "-2000", "1e9")).noneMatch(value -> allows(energy, value));
    }

    /** What ships is written and approved by people, never by a test or a tool. Until then generation is off. */
    @Test
    void whatShipsHasNoApprovalOrIsInForceAndIsNoTestText() throws IOException {
        Path shipped = Path.of("src/main/resources/safety");
        String[] approvals = Files.isDirectory(shipped)
                ? shipped.toFile().list((folder, name) -> name.endsWith(".policy.approval.json")) : new String[0];

        Optional<SafetyPolicy> current = current("classpath:safety/");

        assertThat(current.isPresent()).isEqualTo(approvals.length > 0);
        assertThat(current.toString()).doesNotContain("TEST ONLY");
    }

    private static boolean allows(SafetyPolicy.Measure measure, String value) {
        return measure.allows(new java.math.BigDecimal(value));
    }

    private void assertNotInForce(String policy, String what) {
        assertThat(in(policy)).as(what).isEmpty();
    }

    private Optional<SafetyPolicy> in(String policy) {
        files().policy(1, policy).approve(1, "policy").approve(1, "health");
        return current();
    }

    /** @param value as JSON, or null to leave the field out */
    private static String edited(String at, String value) {
        try {
            JsonNode policy = JSON.readTree(SafetyFixtures.POLICY);
            int last = at.lastIndexOf('/');
            ObjectNode parent = (ObjectNode) policy.at(at.substring(0, last));
            String field = at.substring(last + 1);
            if (value == null) {
                parent.remove(field);
            } else {
                parent.set(field, JSON.readTree(value));
            }
            return policy.toString();
        } catch (IOException ex) {
            throw new IllegalArgumentException(ex);
        }
    }

    private SafetyFixtures files() {
        return new SafetyFixtures(temp);
    }

    private Optional<SafetyPolicy> current() {
        return current(files().location());
    }

    private static Optional<SafetyPolicy> current(String location) {
        return new SafetyPolicyFiles(new DefaultResourceLoader(), new QuestEngineProperties(null, null, null, null,
                null, null, null, null, null, null, null, new Safety(location, null, null), null)).current();
    }
}
