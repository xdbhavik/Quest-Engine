package com.questengine.blueprint;

import java.util.List;

/** Why a template or approval file cannot be used. The loader adds the name of the file. */
class TemplateException extends RuntimeException {

    private static final int SHOWN = 20;

    private final transient List<String> failures;

    TemplateException(List<String> failures) {
        super(failures.size() <= SHOWN ? String.join("; ", failures)
                : String.join("; ", failures.subList(0, SHOWN)) + "; and " + (failures.size() - SHOWN) + " more");
        this.failures = List.copyOf(failures);
    }

    TemplateException(String failure) {
        this(List.of(failure));
    }

    List<String> failures() {
        return failures;
    }
}
