package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.shared.content.ContentHash;
import com.questengine.shared.content.PolicyApproval;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Runs {@code scripts/content/approve-safety.sh} with bash, on a made-up policy in a temporary folder. */
class ApproveSafetyScriptTest {

    @TempDir
    private Path temp;

    @BeforeEach
    void aPolicy() {
        // Windows line endings, which both sides leave out of the hash.
        new SafetyFixtures(temp).policy(1, SafetyFixtures.POLICY.replace("\n", "\r\n"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"policy", "health"})
    void eachApprovalIsAFileOfItsOwnThatTheAppAccepts(String part) throws Exception {
        assertThat(approve("1", part, "A. Reviewer")).isZero();

        assertThat(temp.toFile().list()).containsExactlyInAnyOrder("v1.json", "v1." + part + ".approval.json");
        PolicyApproval written = PolicyApproval.parse(
                Files.readAllBytes(temp.resolve("v1." + part + ".approval.json")));
        assertThat(written.sha256()).isEqualTo(ContentHash.of(Files.readAllBytes(temp.resolve("v1.json"))));
        assertThat(written.approvedBy()).isEqualTo("A. Reviewer");
    }

    @Test
    void anExistingApprovalIsNotReplaced() throws Exception {
        Path approval = temp.resolve("v1.policy.approval.json");
        Files.writeString(approval, "earlier");

        assertThat(approve("1", "policy", "reviewer")).isNotZero();
        assertThat(Files.readString(approval)).isEqualTo("earlier");
    }

    @ParameterizedTest
    @CsvSource({"2, policy, reviewer", "0, policy, reviewer", "../1, policy, reviewer", "1, both, reviewer",
            "1, ../health, reviewer", "1, policy, someone@example.com", "1, health, a\\b", "1, health, ' '"})
    void badArgumentsAreRefused(String version, String part, String handle) throws Exception {
        assertThat(approve(version, part, handle)).isNotZero();
        assertThat(temp.toFile().list()).containsExactly("v1.json");
    }

    @Test
    void whatIsApprovedMustBeSaid() throws Exception {
        assertThat(approve("1", "reviewer")).isNotZero();
        assertThat(temp.toFile().list()).containsExactly("v1.json");
    }

    private int approve(String... arguments) throws Exception {
        // On Windows a plain "bash" may be the one of another system, so Git's is named.
        Path git = Path.of("C:/Program Files/Git/bin/bash.exe");
        Path script = Path.of("../../scripts/content/approve-safety.sh").toAbsolutePath().normalize();
        ProcessBuilder builder = new ProcessBuilder(Files.exists(git) ? git.toString() : "bash",
                script.toString().replace('\\', '/')).redirectErrorStream(true);
        builder.command().addAll(List.of(arguments));
        builder.environment().put("SAFETY_DIR", temp.toString().replace('\\', '/'));
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor(60, TimeUnit.SECONDS)).as(output).isTrue();
        return process.exitValue();
    }
}
