package com.questengine.progress;

import com.questengine.blueprint.ResourceCost;
import com.questengine.blueprint.StartingLevel;
import com.questengine.blueprint.VersionView;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The resources of one node that meet a learner's limits (project plan, section 4.1). Cost and language are hard limits.
 * Level only orders.
 */
final class ResourceSelection {

    private ResourceSelection() {
    }

    record Choice(ResourceFit fit, List<VersionView.ResourceView> resources) {
    }

    /**
     * @param language the one language wanted, null for any. {@code en} takes {@code en-GB}; {@code en-GB} does not take
     *                 {@code en}
     * @param level    resources of this level come first, then those without a level, then the others from the nearest.
     *                 Otherwise they keep their order
     */
    static Choice select(List<VersionView.ResourceView> listed, boolean freeOnly, String language,
            StartingLevel level) {
        if (listed.isEmpty()) {
            return new Choice(ResourceFit.NONE_LISTED, List.of());
        }
        List<VersionView.ResourceView> fitting = listed.stream()
                .filter(resource -> !freeOnly || resource.cost() == ResourceCost.FREE)
                .filter(resource -> language == null || matches(language, resource.language()))
                .sorted(Comparator.comparingInt(resource -> distance(resource, level)))
                .toList();
        return new Choice(fitting.isEmpty() ? ResourceFit.NONE_FIT : ResourceFit.FITS, fitting);
    }

    private static boolean matches(String wanted, String offered) {
        String want = wanted.toLowerCase(Locale.ROOT);
        String have = offered.toLowerCase(Locale.ROOT);
        return have.equals(want) || have.startsWith(want + "-");
    }

    private static int distance(VersionView.ResourceView resource, StartingLevel level) {
        if (resource.level() == null) {
            return 1;
        }
        int steps = Math.abs(resource.level().ordinal() - level.ordinal());
        return steps == 0 ? 0 : steps + 1;
    }
}
