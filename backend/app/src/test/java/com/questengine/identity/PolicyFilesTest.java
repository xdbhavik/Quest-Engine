package com.questengine.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.PolicyLocation;
import com.questengine.shared.content.ContentHash;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.DefaultResourceLoader;

/** Which policy text is in force (task 2.2.8). Every doubt ends with none. */
class PolicyFilesTest {

    private static final byte[] TEXT = "Made-up text.".getBytes(StandardCharsets.UTF_8);

    @TempDir
    private Path temp;

    @Test
    void anApprovedTextIsInForce() {
        files().approved(1, "\r\nMade-up text.\r\nSecond line.\r\n");

        assertThat(current()).contains(new PolicyText(1, "Made-up text.\nSecond line."));
    }

    @Test
    void theNewestApprovedVersionIsInForceAndADraftIsNot() {
        files().approved(2, "Second").approved(10, "Tenth").approved(9, "Ninth").draft(11, "Draft");

        assertThat(current()).contains(new PolicyText(10, "Tenth"));
    }

    @Test
    void aTextWithoutAnApprovalOrAMissingFolderIsNoPolicy() {
        files().draft(1, "Draft");

        assertThat(current()).isEmpty();
        assertThat(current(temp.resolve("nowhere").toUri().toString())).isEmpty();
        assertThat(current("classpath:no-policy/")).isEmpty();
    }

    /** Users may have accepted the newer one, so the older is not brought back. */
    @Test
    void anEditAfterApprovalVoidsItAndDoesNotRestoreTheOneBefore() {
        files().approved(1, "First").approved(2, "Second").draft(2, "Second, edited");

        assertThat(current()).isEmpty();
    }

    @Test
    void anApprovalWithoutItsTextIsNoPolicy() {
        files().write("v1.approval.json", PolicyFixtures.approvalOf(TEXT));

        assertThat(current()).isEmpty();
    }

    @Test
    void anEmptyOversizedOrUnreadableTextIsNoPolicy() {
        for (byte[] text : new byte[][] {" \n".getBytes(StandardCharsets.UTF_8), {(byte) 0xC3, 0x28},
                "x".repeat(PolicyFiles.MAX_BYTES + 1).getBytes(StandardCharsets.UTF_8)}) {
            files().write("v1.md", text).write("v1.approval.json", PolicyFixtures.approvalOf(text));

            assertThat(current()).isEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "null",
            "[]",
            "{}",
            "not json",
            "{\"sha256\":\"HASH\",\"approvedBy\":\"a\"}",
            "{\"sha256\":\"HASH\",\"approvedBy\":\" \",\"approvedOn\":\"2026-01-02\"}",
            "{\"sha256\":\"HASH\",\"approvedOn\":\"2026-01-02\"}",
            "{\"approvedBy\":\"a\",\"approvedOn\":\"2026-01-02\"}",
            "{\"sha256\":\"HASH\",\"approvedBy\":\"a\",\"approvedOn\":\"yesterday\"}",
            "{\"sha256\":\"HASH\",\"approvedBy\":\"a\",\"approvedOn\":\"2026-01-02\",\"more\":1}",
            "{\"sha256\":\"HASH\",\"approvedBy\":\"a\",\"approvedOn\":\"2026-01-02\"} {}",
    })
    void aBrokenApprovalApprovesNothing(String approval) {
        files().write("v1.md", TEXT).write("v1.approval.json",
                approval.replace("HASH", ContentHash.of(TEXT)).getBytes(StandardCharsets.UTF_8));

        assertThat(current()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"v01.approval.json", "v0.approval.json", "V1.approval.json", "policy.approval.json"})
    void aMisnamedApprovalIsIgnored(String name) {
        files().write("v1.md", TEXT).write(name, PolicyFixtures.approvalOf(TEXT));

        assertThat(current()).isEmpty();
    }

    /** What ships is written and approved by a person, never by a test or a tool: this only checks that it loads. */
    @Test
    void whatShipsIsEitherInForceOrNotApprovedAtAll() {
        Path shipped = Path.of("src/main/resources/policy");
        boolean approved = Files.isDirectory(shipped)
                && Optional.ofNullable(shipped.toFile().list((folder, name) -> name.endsWith(".approval.json")))
                        .orElseThrow().length > 0;

        assertThat(current("classpath:policy/").isPresent()).isEqualTo(approved);
    }

    private PolicyFixtures files() {
        return new PolicyFixtures(temp);
    }

    private Optional<PolicyText> current() {
        return current(files().location());
    }

    private static Optional<PolicyText> current(String location) {
        return new PolicyFiles(new DefaultResourceLoader(), new QuestEngineProperties(null, null, null, null, null,
                new PolicyLocation(location), null, null, null, null, null, null, null)).current();
    }
}
