package com.questengine.identity;

import java.util.Locale;

/** Shared rules for what people type when they register or sign in. */
final class Credentials {

    /** Printable ASCII with no spaces. */
    static final String ASCII = "[\\x21-\\x7e]*";
    static final int MIN_PASSWORD_LENGTH = 12;
    static final int MAX_PASSWORD_BYTES = 72;

    private Credentials() {
    }

    /** Emails and usernames are stored this way, so their unique keys ignore letter case. */
    static String normalize(String value) {
        return value == null ? null : value.strip().toLowerCase(Locale.ROOT);
    }
}
