package com.questengine.blueprint;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

/** Which files are found, in folders on disk and inside a jar, which is how they ship. */
class TemplateSourceTest {

    private final TemplateSource source = new TemplateSource(new DefaultResourceLoader());

    @TempDir
    private Path temp;

    @Test
    void everyFolderIsFoundByItself() throws IOException {
        file("catalog/zebra/v1.json");
        file("catalog/apple/v1.json");
        file("catalog/apple/v1.approval.json");
        file("catalog/apple/v2.json");
        file("catalog/apple/v02.json");
        file("catalog/apple/notes.json");
        file("catalog/apple/readme.md");
        file("catalog/stray.json");

        var folders = source.discover(temp.resolve("catalog").toUri().toString());

        assertThat(folders).extracting(TemplateSource.Folder::name).containsExactly("apple", "zebra");
        assertThat(folders.get(0).versions().keySet()).containsExactly(1, 2);
        assertThat(folders.get(0).versions().get(1).approval()).isNotNull();
        assertThat(folders.get(0).versions().get(2).approval()).isNull();
        assertThat(folders.get(0).unknown()).containsExactlyInAnyOrder("v02.json", "notes.json");
    }

    @Test
    void theyAreFoundInsideAJar() throws IOException {
        Path jar = temp.resolve("app.jar");
        try (OutputStream out = Files.newOutputStream(jar); JarOutputStream entries = new JarOutputStream(out)) {
            for (String name : new String[] {"catalog/", "catalog/made-up/", "catalog/made-up/v1.json"}) {
                entries.putNextEntry(new JarEntry(name));
                if (!name.endsWith("/")) {
                    entries.write("{}".getBytes(StandardCharsets.UTF_8));
                }
                entries.closeEntry();
            }
        }
        try (URLClassLoader loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
            var folders = new TemplateSource(new DefaultResourceLoader(loader)).discover("classpath:catalog/");

            assertThat(folders).extracting(TemplateSource.Folder::name).containsExactly("made-up");
            assertThat(TemplateSource.read(folders.get(0).versions().get(1).template(), 100)).asString()
                    .isEqualTo("{}");
        }
    }

    @Test
    void aMissingLocationHoldsNothing() {
        assertThat(source.discover("classpath:no-such-catalog/")).isEmpty();
        assertThat(source.discover(temp.resolve("nowhere").toUri().toString())).isEmpty();
    }

    @Test
    void noMoreThanOneByteOverTheLimitIsRead() throws IOException {
        Path file = temp.resolve("catalog/made-up/v1.json");
        Files.createDirectories(file.getParent());
        Files.write(file, new byte[1000]);

        var found = source.discover(temp.resolve("catalog").toUri().toString()).get(0).versions().get(1).template();

        assertThat(TemplateSource.read(found, 10)).hasSize(11);
    }

    private void file(String path) throws IOException {
        Path file = temp.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{}");
    }
}
