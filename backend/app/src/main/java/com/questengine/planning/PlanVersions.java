package com.questengine.planning;

import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What made and checked a plan. All four are part of the cache key, so a new version of any of them misses every older
 * entry (project plan, section 7). Packages 2.4 and 2.5 supply them.
 */
public record PlanVersions(String model, String generator, String validation, String safety) {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._:/-]{1,100}");

    public PlanVersions {
        if (!Stream.of(model, generator, validation, safety)
                .allMatch(name -> name != null && NAME.matcher(name).matches())) {
            throw new IllegalArgumentException("Each version is 1 to 100 letters, digits, dots, colons, slashes, "
                    + "underscores or hyphens");
        }
    }
}
