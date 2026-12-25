package com.questengine.blueprint;

import static com.questengine.blueprint.TemplateSamples.approvalOf;
import static com.questengine.blueprint.TemplateSamples.bytes;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** A catalog of made-up templates in a temporary folder. */
final class CatalogFiles {

    private final Path root;

    CatalogFiles(Path root) {
        this.root = root;
    }

    String location() {
        return root.toUri().toString();
    }

    /** Writes a template and an approval of exactly that content. */
    CatalogFiles approved(String folder, int version, Object template) {
        byte[] content = content(template);
        write(folder + "/v" + version + ".json", content);
        return write(folder + "/v" + version + ".approval.json", approvalOf(content));
    }

    CatalogFiles approved(Map<String, Object> template) {
        return approved((String) template.get("template"), (int) template.get("version"), template);
    }

    CatalogFiles unapproved(String folder, int version, Object template) {
        return write(folder + "/v" + version + ".json", content(template));
    }

    CatalogFiles write(String path, byte[] content) {
        try {
            Path file = root.resolve(path);
            Files.createDirectories(file.getParent());
            Files.write(file, content);
            return this;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static byte[] content(Object template) {
        return template instanceof byte[] ready ? ready : bytes(template);
    }
}
