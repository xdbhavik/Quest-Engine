package com.questengine.blueprint;

import com.questengine.graph.ValidationResult;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * The gates a template passes before it can be loaded (task 1.5.6): the cleaning, field rules, URL rule and graph
 * validator of a user's save, and the rules only curated content has. Sizes are checked first, so the later checks run
 * over a bounded number of elements.
 */
@Component
class TemplateRules {

    static final Pattern NAME = Pattern.compile("[a-z0-9-]{1,40}");
    static final int MAX_GOAL = 120;
    static final int MAX_QUESTION = 300;
    /** (P) */
    static final int MAX_ALIASES = 20;

    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");

    private final Validator validator;
    private final DraftGraph graph;

    TemplateRules(Validator validator, DraftGraph graph) {
        this.validator = validator;
        this.graph = graph;
    }

    /** A template that passed, cleaned and ready to store. */
    record Checked(
            String goal,
            String title,
            String summary,
            List<Name> names,
            DraftRequest draft,
            Map<String, UUID> nodeKeys,
            List<PlacementRule> placements) {
    }

    /** @param key the name as it is compared with other names */
    record Name(String name, String key) {
    }

    record PlacementRule(UUID nodeKey, StartingLevel from, String question) {
    }

    /**
     * @param folder  the folder the file is in
     * @param version the number in the file's name
     * @throws TemplateException listing what is wrong
     */
    Checked check(TemplateFile file, String folder, int version) {
        List<String> failures = new ArrayList<>();
        if (!NAME.matcher(folder).matches() || !folder.equals(file.template())) {
            failures.add("template must be the folder name, of lowercase letters, digits and hyphens, at most 40");
        }
        if (!Objects.equals(file.version(), version)) {
            failures.add("version must be " + version + ", as in the file name");
        }
        String goal = line("goal", file.goal(), MAX_GOAL, failures);
        List<Name> names = names(goal, file.aliases(), failures);
        String title = line("title", file.title(), DraftRequest.MAX_TITLE, failures);
        String summary = PlainText.block(file.summary(), DraftRequest.MAX_DESCRIPTION);
        length("summary", summary, DraftRequest.MAX_DESCRIPTION, failures);
        checkShape(file, failures);
        // Nothing below runs over lists that are missing, hold nulls or are too long.
        stopIfAny(failures);

        checkNodes(file.nodes(), failures);
        List<PlacementRule> placements = placements(file, failures);
        stopIfAny(failures);

        DraftRequest draft = file.toDraft();
        for (int i = 0; i < draft.nodes().size(); i++) {
            if (draft.nodes().get(i).description() == null) {
                failures.add("nodes[" + i + "].description is required");
            }
        }
        validator.validate(draft).stream()
                .sorted(Comparator.comparing((ConstraintViolation<DraftRequest> v) -> v.getPropertyPath().toString())
                        .thenComparing(ConstraintViolation::getMessage))
                .forEach(v -> failures.add(v.getPropertyPath() + " " + v.getMessage()));
        stopIfAny(failures);

        if (graph.validate(draft) instanceof ValidationResult.Invalid invalid) {
            invalid.failures().forEach(failure ->
                    failures.add(failure.code() + " " + failure.nodeKeys() + ": " + failure.message()));
        }
        stopIfAny(failures);
        checkCreditOrder(file.nodes(), failures);
        stopIfAny(failures);

        return new Checked(goal, title, summary, names, draft, file.nodeKeys(), placements);
    }

    private static void stopIfAny(List<String> failures) {
        if (!failures.isEmpty()) {
            throw new TemplateException(failures);
        }
    }

    private static String line(String field, String value, int max, List<String> failures) {
        String cleaned = PlainText.line(value, max);
        length(field, cleaned, max, failures);
        return cleaned;
    }

    private static boolean length(String field, String cleaned, int max, List<String> failures) {
        if (cleaned == null || cleaned.isEmpty() || cleaned.length() > max) {
            failures.add(field + " is required and at most " + max + " characters");
            return false;
        }
        return true;
    }

    /** The goal first, then the aliases, none of them saying the same as another. */
    private static List<Name> names(String goal, List<String> aliases, List<String> failures) {
        if (aliases == null || aliases.size() > MAX_ALIASES) {
            failures.add("aliases is required, as a list of at most " + MAX_ALIASES);
            return List.of();
        }
        List<Name> names = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (int i = -1; i < aliases.size(); i++) {
            String field = i < 0 ? "goal" : "aliases[" + i + "]";
            String name = i < 0 ? goal : PlainText.line(aliases.get(i), MAX_GOAL);
            // The goal has already been reported if it is not valid.
            if (name == null || name.isEmpty() || name.length() > MAX_GOAL) {
                if (i >= 0) {
                    length(field, name, MAX_GOAL, failures);
                }
                continue;
            }
            String key = nameKey(name);
            if (key.length() > MAX_GOAL) {
                failures.add(field + " is too long once in lowercase");
            } else if (!used.add(key)) {
                failures.add(field + " repeats another name of this template");
            } else {
                names.add(new Name(name, key));
            }
        }
        return names;
    }

    /** How two names are compared: in NFC form and lowercase, with each run of spaces as one. Takes a cleaned name. */
    static String nameKey(String name) {
        String spaced = SPACES.matcher(name.toLowerCase(Locale.ROOT)).replaceAll(" ");
        return Normalizer.normalize(spaced, Normalizer.Form.NFC).strip();
    }

    /** Every list is there, holds no null and is no longer than a draft's may be. */
    private void checkShape(TemplateFile file, List<String> failures) {
        List<TemplateFile.NodeEntry> nodes = file.nodes();
        if (nodes == null || nodes.isEmpty() || nodes.size() > graph.limits().maxNodes()) {
            failures.add("nodes is required, as a list of 1 to " + graph.limits().maxNodes());
            return;
        }
        long links = 0;
        for (int i = 0; i < nodes.size(); i++) {
            TemplateFile.NodeEntry node = nodes.get(i);
            if (node == null) {
                failures.add("nodes[" + i + "] must not be null");
                continue;
            }
            String field = "nodes[" + i + "].";
            if (bounded(field + "prerequisites", node.prerequisites(), graph.limits().maxEdges(), failures)) {
                links += node.prerequisites().size();
            }
            bounded(field + "checklist", node.checklist(), DraftRequest.MAX_ITEMS_PER_NODE, failures);
            bounded(field + "resources", node.resources(), DraftRequest.MAX_RESOURCES_PER_NODE, failures);
        }
        if (links > graph.limits().maxEdges()) {
            failures.add("a template can have at most " + graph.limits().maxEdges() + " prerequisites");
        }
    }

    private static boolean bounded(String field, List<?> list, int max, List<String> failures) {
        if (list == null || list.size() > max || list.stream().anyMatch(Objects::isNull)) {
            failures.add(field + " is required, as a list of at most " + max + " with no nulls");
            return false;
        }
        return true;
    }

    /** Keys, repeats and the content every curated node must have. */
    private static void checkNodes(List<TemplateFile.NodeEntry> nodes, List<String> failures) {
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < nodes.size(); i++) {
            TemplateFile.NodeEntry node = nodes.get(i);
            String field = "nodes[" + i + "].";
            key(field + "key", node.key(), keys, failures);
            Set<String> before = new HashSet<>();
            for (int j = 0; j < node.prerequisites().size(); j++) {
                key(field + "prerequisites[" + j + "]", node.prerequisites().get(j), before, failures);
            }
            if (node.checklist().isEmpty()) {
                failures.add(field + "checklist needs at least one item");
            }
            Set<String> items = new HashSet<>();
            for (int j = 0; j < node.checklist().size(); j++) {
                key(field + "checklist[" + j + "].key", node.checklist().get(j).key(), items, failures);
            }
            if (node.resources().isEmpty()) {
                failures.add(field + "resources needs at least one resource");
            }
            Set<String> urls = new HashSet<>();
            for (int j = 0; j < node.resources().size(); j++) {
                String url = node.resources().get(j).url();
                if (url != null && !urls.add(url)) {
                    failures.add(field + "resources[" + j + "].url is used twice in this node");
                }
            }
        }
    }

    private static void key(String field, String key, Set<String> used, List<String> failures) {
        if (key == null || !NAME.matcher(key).matches()) {
            failures.add(field + " must be lowercase letters, digits and hyphens, at most 40");
        } else if (!used.add(key)) {
            failures.add(field + " repeats " + key);
        }
    }

    private static List<PlacementRule> placements(TemplateFile file, List<String> failures) {
        List<PlacementRule> rules = new ArrayList<>();
        for (int i = 0; i < file.nodes().size(); i++) {
            TemplateFile.NodeEntry node = file.nodes().get(i);
            TemplateFile.Placement placement = node.placement();
            if (placement == null) {
                continue;
            }
            String field = "nodes[" + i + "].placement";
            if (Boolean.TRUE.equals(node.requiredGoal())) {
                failures.add(field + " is not allowed on a required goal, which is never credited");
            }
            if (placement.from() == null) {
                failures.add(field + ".from is required");
            }
            String question = line(field + ".question", placement.question(), MAX_QUESTION, failures);
            if (node.key() != null) {
                rules.add(new PlacementRule(TemplateKeys.node(file.template(), node.key()), placement.from(),
                        question));
            }
        }
        return rules;
    }

    /**
     * A node that can be credited may depend only on nodes that can be credited from the same or a lower level, so that
     * credit never skips over something the learner still has to do.
     */
    private static void checkCreditOrder(List<TemplateFile.NodeEntry> nodes, List<String> failures) {
        Map<String, TemplateFile.Placement> placed = new HashMap<>();
        nodes.stream()
                .filter(node -> node.placement() != null)
                .forEach(node -> placed.put(node.key(), node.placement()));
        for (TemplateFile.NodeEntry node : nodes) {
            if (node.placement() == null) {
                continue;
            }
            for (String before : node.prerequisites()) {
                TemplateFile.Placement earlier = placed.get(before);
                if (earlier == null || earlier.from().compareTo(node.placement().from()) > 0) {
                    failures.add("node " + node.key() + " can be credited from " + node.placement().from()
                            + ", so its prerequisite " + before + " must be creditable from that level or lower");
                }
            }
        }
    }
}
