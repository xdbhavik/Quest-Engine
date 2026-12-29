package com.questengine.planning;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.content.ContentHash;
import com.questengine.shared.content.PolicyApproval;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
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
 * The safety policy in force (tasks 2.5.1 and 2.5.5), read once at startup. {@code v<n>.json} is in force with
 * {@code v<n>.policy.approval.json}, and its health part only with {@code v<n>.health.approval.json} as well, which a
 * qualified reviewer gives. The newest version with a policy approval counts. If it cannot be used, such as after an
 * edit, there is no policy: an older version is not put back in force. Without a policy nothing is generated.
 */
@Component
class SafetyPolicyFiles {

    private static final Logger log = LoggerFactory.getLogger(SafetyPolicyFiles.class);
    private static final Pattern APPROVAL = Pattern.compile("v([1-9][0-9]{0,5})\\.(policy|health)\\.approval\\.json");

    private final SafetyPolicy current;

    SafetyPolicyFiles(ResourceLoader resources, QuestEngineProperties properties) {
        this.current = load(new PathMatchingResourcePatternResolver(resources), properties.safety().location());
    }

    /** Its health part is null unless that is approved too. */
    Optional<SafetyPolicy> current() {
        return Optional.ofNullable(current);
    }

    private static SafetyPolicy load(PathMatchingResourcePatternResolver resolver, String location) {
        String root = location.endsWith("/") ? location : location + "/";
        TreeMap<Integer, Resource> policyApprovals = new TreeMap<>();
        TreeMap<Integer, Resource> healthApprovals = new TreeMap<>();
        try {
            for (Resource file : resolver.getResources(root + "*.approval.json")) {
                Matcher name = APPROVAL.matcher(String.valueOf(file.getFilename()));
                if (name.matches()) {
                    (name.group(2).equals("policy") ? policyApprovals : healthApprovals)
                            .put(Integer.valueOf(name.group(1)), file);
                } else {
                    log.error("Safety approval {} was ignored: approvals are named v<n>.policy.approval.json and "
                            + "v<n>.health.approval.json", file.getFilename());
                }
            }
        } catch (FileNotFoundException ex) {
            // The folder does not exist, so it holds none.
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot list the safety policy at " + root, ex);
        }
        if (policyApprovals.isEmpty()) {
            log.info("There is no approved safety policy at {}, so nothing is generated", root);
            return null;
        }
        int version = policyApprovals.lastKey();
        try {
            byte[] file = read(resolver.getResource(root + "v" + version + ".json"), SafetyPolicy.MAX_BYTES);
            PolicyApproval approval = approval(policyApprovals.get(version), file);
            SafetyPolicy policy = SafetyPolicy.parse(version, file);
            log.info("Safety policy version {} is in force, approved by {}", version, approval.approvedBy());
            return isHealthApproved(policy, healthApprovals.get(version), file) ? policy : policy.withoutHealth();
        } catch (FileNotFoundException ex) {
            log.error("Safety policy version {} is not in force, so nothing is generated: its file is missing", version);
        } catch (IllegalArgumentException ex) {
            log.error("Safety policy version {} is not in force, so nothing is generated: {}", version,
                    ex.getMessage());
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot read the safety policy at " + root, ex);
        }
        return null;
    }

    private static boolean isHealthApproved(SafetyPolicy policy, Resource approval, byte[] file) throws IOException {
        if (approval == null) {
            log.info("The health part of safety policy version {} is not approved, so no health plan is made",
                    policy.version());
            return false;
        }
        try {
            PolicyApproval health = approval(approval, file);
            if (policy.health() == null) {
                throw new IllegalArgumentException("the policy has none");
            }
            log.info("The health part of safety policy version {} is in force, approved by {}", policy.version(),
                    health.approvedBy());
            return true;
        } catch (IllegalArgumentException ex) {
            log.error("The health part of safety policy version {} is not in force, so no health plan is made: {}",
                    policy.version(), ex.getMessage());
            return false;
        }
    }

    private static PolicyApproval approval(Resource approval, byte[] file) throws IOException {
        PolicyApproval read = PolicyApproval.parse(read(approval, PolicyApproval.MAX_BYTES));
        if (!read.sha256().equals(ContentHash.of(file))) {
            throw new IllegalArgumentException("it was changed after it was approved");
        }
        return read;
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
