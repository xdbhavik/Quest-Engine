package com.questengine.blueprint;

import static com.questengine.blueprint.TemplateSamples.bytes;
import static com.questengine.blueprint.TemplateSamples.template;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Runs {@code scripts/content/approve.sh} with bash, on made-up templates in a temporary catalog. */
class ApproveScriptTest {

    @TempDir
    private Path temp;

    private Path file;
    private Path approval;

    @BeforeEach
    void aTemplate() throws IOException {
        file = temp.resolve("catalog/made-up/v1.json");
        approval = temp.resolve("catalog/made-up/v1.approval.json");
        Files.createDirectories(file.getParent());
        Files.write(file, bytes(template("made-up", 1)));
    }

    @Test
    void itWritesAnApprovalThatTheLoaderAccepts() throws Exception {
        // Windows line endings, which both sides leave out of the hash.
        Files.writeString(file, Files.readString(file).replace("\r\n", "\n").replace("\n", "\r\n"));

        Result result = approve("made-up", "1", "A. Reviewer");

        assertThat(result.exit()).as(result.output()).isZero();
        TemplateApproval written = TemplateApproval.parse(Files.readAllBytes(approval));
        assertThat(written.sha256()).isEqualTo(TemplateApproval.hash(Files.readAllBytes(file)));
        assertThat(written.approvedBy()).isEqualTo("A. Reviewer");
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        assertThat(written.approvedOn()).isBetween(today.minusDays(1), today);
        assertThat(written.linksCheckedOn()).isEqualTo(written.approvedOn());
    }

    @Test
    void anExistingApprovalIsNotReplaced() throws Exception {
        Files.writeString(approval, "earlier");

        Result result = approve("made-up", "1", "reviewer");

        assertThat(result.exit()).isNotZero();
        assertThat(result.output()).contains("already exists");
        assertThat(Files.readString(approval)).isEqualTo("earlier");
    }

    @Test
    void aMissingVersionIsRefused() throws Exception {
        Result result = approve("made-up", "2", "reviewer");

        assertThat(result.exit()).isNotZero();
        assertThat(result.output()).contains("there is no");
        assertThat(file.resolveSibling("v2.approval.json")).doesNotExist();
    }

    @ParameterizedTest
    @CsvSource({
            "Made-Up, 1, reviewer",
            "../made-up, 1, reviewer",
            "made-up, 0, reviewer",
            "made-up, one, reviewer",
            "made-up, 1, someone@example.com",
            "made-up, 1, a\\b",
            "made-up, 1, ' '",
    })
    void badArgumentsAreRefused(String name, String version, String handle) throws Exception {
        Result result = approve(name, version, handle);

        assertThat(result.exit()).isNotZero();
        assertThat(approval).doesNotExist();
    }

    private record Result(int exit, String output) {
    }

    private Result approve(String... arguments) throws Exception {
        // On Windows a plain "bash" may be the one of another system, so Git's is named.
        Path git = Path.of("C:/Program Files/Git/bin/bash.exe");
        String bash = Files.exists(git) ? git.toString() : "bash";
        Path script = Path.of("../../scripts/content/approve.sh").toAbsolutePath().normalize();
        ProcessBuilder builder = new ProcessBuilder(bash, script.toString().replace('\\', '/'))
                .redirectErrorStream(true);
        builder.command().addAll(java.util.List.of(arguments));
        builder.environment().put("CATALOG_DIR", temp.resolve("catalog").toString().replace('\\', '/'));
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
        return new Result(process.exitValue(), output);
    }
}
