package com.questengine.planning;

import com.questengine.blueprint.HttpUrlValidator;
import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.PlanBlueprint.PlanNode;
import com.questengine.blueprint.PlanBlueprint.PlanResource;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The sites that a generated plan may link to (task 2.4.7). Models invent addresses, so a link to anywhere else is
 * dropped rather than shown. The server fetches none of them: one that stays may still lead to no page.
 */
final class ResourceHosts {

    /** No port, no user name, no address in numbers, and nothing that only looks like a letter. */
    private static final Pattern NAME = Pattern.compile("([a-z0-9]([a-z0-9-]*[a-z0-9])?\\.)+[a-z]{2,}");
    private static final HttpUrlValidator WEB_ADDRESS = new HttpUrlValidator();

    private final List<String> allowed;

    /** @param allowed names such as {@code example.org}, or {@code *.example.org} for whatever is below it */
    ResourceHosts(List<String> allowed) {
        this.allowed = List.copyOf(allowed);
    }

    /** The plan without the links that are not allowed. */
    PlanBlueprint filter(PlanBlueprint plan) {
        return new PlanBlueprint(plan.nodes().stream()
                .map(node -> new PlanNode(node.key(), node.title(), node.description(), node.tier(),
                        node.estimatedMinutes(), node.requiredGoal(), node.checklist(),
                        node.resources().stream().filter(link -> allows(link)).toList()))
                .toList(), plan.edges());
    }

    private boolean allows(PlanResource link) {
        return link.url() != null && allows(link.url());
    }

    boolean allows(String url) {
        // It has been checked for characters that a browser and this parser read differently.
        if (!WEB_ADDRESS.isValid(url, null)) {
            return false;
        }
        URI address = URI.create(url);
        String host = address.getRawAuthority().toLowerCase(Locale.ROOT);
        return "https".equalsIgnoreCase(address.getScheme()) && NAME.matcher(host).matches()
                && allowed.stream().anyMatch(name -> name.startsWith("*.")
                        ? host.endsWith(name.substring(1)) : host.equals(name));
    }
}
