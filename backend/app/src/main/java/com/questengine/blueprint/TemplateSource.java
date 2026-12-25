package com.questengine.blueprint;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * Finds the template files: every folder under the catalog location, whatever its name, with its {@code v<n>.json} and
 * {@code v<n>.approval.json}. Nothing else needs to know which templates there are.
 */
@Component
class TemplateSource {

    private static final Pattern FILE = Pattern.compile("v([1-9][0-9]{0,5})(\\.approval)?\\.json");

    private final PathMatchingResourcePatternResolver resolver;

    TemplateSource(ResourceLoader resources) {
        this.resolver = new PathMatchingResourcePatternResolver(resources);
    }

    /**
     * @param versions the template and approval files by version number
     * @param unknown  the names of {@code .json} files that are neither
     */
    record Folder(String name, NavigableMap<Integer, Version> versions, List<String> unknown) {
    }

    /** Either file may be missing. */
    static final class Version {

        private Resource template;
        private Resource approval;

        Resource template() {
            return template;
        }

        Resource approval() {
            return approval;
        }
    }

    /** The folders in the order of their names. A location that does not exist holds none. */
    List<Folder> discover(String location) {
        String root = location.endsWith("/") ? location : location + "/";
        Map<String, Folder> folders = new TreeMap<>();
        try {
            for (Resource file : resolver.getResources(root + "*/*.json")) {
                String[] path = file.getURL().getPath().split("/");
                Folder folder = folders.computeIfAbsent(path[path.length - 2],
                        name -> new Folder(name, new TreeMap<>(), new ArrayList<>()));
                Matcher name = FILE.matcher(path[path.length - 1]);
                if (!name.matches()) {
                    folder.unknown().add(path[path.length - 1]);
                    continue;
                }
                Version version = folder.versions()
                        .computeIfAbsent(Integer.valueOf(name.group(1)), number -> new Version());
                if (name.group(2) == null) {
                    version.template = file;
                } else {
                    version.approval = file;
                }
            }
        } catch (FileNotFoundException ex) {
            return List.of();
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot list the catalog at " + location, ex);
        }
        return List.copyOf(folders.values());
    }

    /** At most one byte more than the limit, which is enough to refuse a file that is too large. */
    static byte[] read(Resource file, int maxBytes) {
        try (InputStream in = file.getInputStream()) {
            return in.readNBytes(maxBytes + 1);
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot read " + file.getDescription(), ex);
        }
    }
}
