package com.questengine.identity;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.content.ContentHash;
import com.questengine.shared.content.PolicyApproval;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * The privacy policy and terms in force (task 2.2.8), read once at startup from {@code v<n>.md} and
 * {@code v<n>.approval.json}. The newest version that has an approval is the current one, and a newer text without one is
 * a draft. If that version cannot be used, such as after an edit, there is no current policy: an older version is not put
 * back in force, as users may have accepted the newer one. Without a current policy nothing is shared.
 */
@Component
class PolicyFiles {

    /** (P) */
    static final int MAX_BYTES = 256 * 1024;

    private static final Logger log = LoggerFactory.getLogger(PolicyFiles.class);
    private static final Pattern APPROVAL = Pattern.compile("v([1-9][0-9]{0,5})\\.approval\\.json");

    private final PolicyText current;

    PolicyFiles(ResourceLoader resources, QuestEngineProperties properties) {
        this.current = load(new PathMatchingResourcePatternResolver(resources), properties.policy().location());
    }

    Optional<PolicyText> current() {
        return Optional.ofNullable(current);
    }

    private static PolicyText load(PathMatchingResourcePatternResolver resolver, String location) {
        String root = location.endsWith("/") ? location : location + "/";
        Map.Entry<Integer, Resource> newest = approvals(resolver, root).lastEntry();
        if (newest == null) {
            log.info("There is no approved privacy policy at {}, so none is asked for and nothing is shared", root);
            return null;
        }
        int version = newest.getKey();
        try {
            byte[] file = read(resolver.getResource(root + "v" + version + ".md"), MAX_BYTES);
            if (file.length > MAX_BYTES) {
                throw new IllegalArgumentException("it is larger than " + MAX_BYTES + " bytes");
            }
            PolicyApproval approval = PolicyApproval.parse(read(newest.getValue(), PolicyApproval.MAX_BYTES));
            if (!approval.sha256().equals(ContentHash.of(file))) {
                throw new IllegalArgumentException("it was changed after it was approved");
            }
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(file)).toString()
                    .replace("\r", "").strip();
            if (text.isEmpty()) {
                throw new IllegalArgumentException("it is empty");
            }
            log.info("Privacy policy version {} is in force, approved by {}", version, approval.approvedBy());
            return new PolicyText(version, text);
        } catch (CharacterCodingException ex) {
            log.error("Privacy policy version {} is not in force, so nothing is shared: it is not UTF-8", version);
        } catch (FileNotFoundException ex) {
            log.error("Privacy policy version {} is not in force, so nothing is shared: its text is missing", version);
        } catch (IllegalArgumentException ex) {
            log.error("Privacy policy version {} is not in force, so nothing is shared: {}", version, ex.getMessage());
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot read the privacy policy at " + root, ex);
        }
        return null;
    }

    private static TreeMap<Integer, Resource> approvals(PathMatchingResourcePatternResolver resolver, String root) {
        TreeMap<Integer, Resource> found = new TreeMap<>();
        try {
            for (Resource file : resolver.getResources(root + "*.approval.json")) {
                Matcher name = APPROVAL.matcher(String.valueOf(file.getFilename()));
                if (name.matches()) {
                    found.put(Integer.valueOf(name.group(1)), file);
                } else {
                    log.error("Privacy policy approval {} was ignored: approvals are named v<n>.approval.json",
                            file.getFilename());
                }
            }
        } catch (FileNotFoundException ex) {
            // The folder does not exist, so it holds none.
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot list the privacy policy at " + root, ex);
        }
        return found;
    }

    /** At most one byte more than the limit, which is enough to refuse a file that is too large. */
    private static byte[] read(Resource file, int maxBytes) throws IOException {
        if (!file.exists()) {
            throw new FileNotFoundException(file.getDescription());
        }
        try (InputStream in = file.getInputStream()) {
            return in.readNBytes(maxBytes + 1);
        }
    }
}
