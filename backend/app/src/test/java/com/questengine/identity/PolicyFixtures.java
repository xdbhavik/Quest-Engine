package com.questengine.identity;

import com.questengine.shared.content.ContentHash;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** A folder of made-up policy texts. None of them is, or stands for, the real wording. */
public final class PolicyFixtures {

    private final Path root;

    public PolicyFixtures(Path root) {
        this.root = root;
    }

    public String location() {
        return root.toUri().toString();
    }

    /** Writes a text and an approval of exactly that text. */
    public PolicyFixtures approved(int version, String text) {
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        return write("v" + version + ".md", content).write("v" + version + ".approval.json", approvalOf(content));
    }

    PolicyFixtures draft(int version, String text) {
        return write("v" + version + ".md", text.getBytes(StandardCharsets.UTF_8));
    }

    PolicyFixtures write(String file, byte[] content) {
        try {
            Files.write(root.resolve(file), content);
            return this;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    static byte[] approvalOf(byte[] text) {
        return approval(ContentHash.of(text), "test-reviewer", "2026-01-02");
    }

    static byte[] approval(String sha256, String by, String on) {
        return "{\"sha256\":\"%s\",\"approvedBy\":\"%s\",\"approvedOn\":\"%s\"}".formatted(sha256, by, on)
                .getBytes(StandardCharsets.UTF_8);
    }
}
