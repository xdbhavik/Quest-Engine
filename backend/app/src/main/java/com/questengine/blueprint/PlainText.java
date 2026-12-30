package com.questengine.blueprint;

import java.text.Normalizer;

/**
 * What "sanitize" means for user-authored text (project plan, section 10). The text is kept as plain text. Removed are
 * control characters (a block keeps line breaks and tabs), unpaired surrogates, the bidirectional embeddings, overrides
 * and isolates (U+202A to U+202E, U+2066 to U+2069) and, in a single line, the line and paragraph separators. The rest is
 * put in NFC form and stripped of leading and trailing whitespace. Other invisible characters, such as zero-width ones
 * and direction marks, are kept. Markup is stored as written and is never rendered as HTML, so that text such as
 * {@code vector<int>} survives.
 *
 * <p>This runs while the body is read, before the length rules, and putting a long run of combining marks in order
 * takes time that grows with the square of its length. So text far over the maximum of its field is not put in NFC
 * form: it is returned as it is, still too long, for the length rule to refuse.
 */
public final class PlainText {

    /** NFC makes at most this many UTF-16 units into one, so longer text cannot come within its maximum. */
    private static final int MAX_SHRINK = 4;

    private PlainText() {
    }

    /** For a single line, such as a title. */
    public static String line(String text, int max) {
        return clean(text, max, false);
    }

    /** For text that may run over several lines, so line breaks and tabs stay. */
    public static String block(String text, int max) {
        return clean(text, max, true);
    }

    private static String clean(String text, int max, boolean keepBreaks) {
        if (text == null) {
            return null;
        }
        StringBuilder kept = new StringBuilder(text.length());
        // A surrogate without its partner comes through codePoints() as a code point of its own.
        text.codePoints()
                .filter(c -> allowed(c, keepBreaks))
                .forEach(kept::appendCodePoint);
        // Stripped first as well, so that space around a text does not count towards its length.
        String stripped = kept.toString().strip();
        if (stripped.length() > MAX_SHRINK * max) {
            return stripped;
        }
        return Normalizer.normalize(stripped, Normalizer.Form.NFC).strip();
    }

    private static boolean allowed(int c, boolean keepBreaks) {
        if (keepBreaks && (c == '\n' || c == '\r' || c == '\t')) {
            return true;
        }
        int type = Character.getType(c);
        if (type == Character.CONTROL || type == Character.SURROGATE) {
            return false;
        }
        if (!keepBreaks && (type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR)) {
            return false;
        }
        // Embeddings, overrides and isolates, which can make text read in another order than it is stored.
        return !(c >= 0x202A && c <= 0x202E) && !(c >= 0x2066 && c <= 0x2069);
    }
}
