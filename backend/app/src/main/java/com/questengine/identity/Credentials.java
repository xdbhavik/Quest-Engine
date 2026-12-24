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

    /**
     * Emails and usernames are stored this way, so their unique keys ignore letter case. This runs before validation and
     * the rate limit, and lowercasing some non-ASCII text takes quadratic time. Such text is returned as it came: the
     * constraints accept only ASCII, so it is refused and never stored.
     */
    static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String stripped = value.strip();
        return isAscii(stripped) ? stripped.toLowerCase(Locale.ROOT) : value;
    }

    static boolean isAscii(String value) {
        return value.chars().allMatch(c -> c < 128);
    }
}
