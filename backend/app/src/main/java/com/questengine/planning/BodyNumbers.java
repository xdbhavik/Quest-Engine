package com.questengine.planning;

import com.questengine.planning.SafetyCheck.Target;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds numbers with a unit of body weight, food energy or medicine (task 2.5.3). The check has to report every one of
 * them, so that a target it did not see is not taken for none. Only these units are known, and other numbers, such as
 * hours of fasting, are for the model alone to find. The units are PLACEHOLDERS.
 */
final class BodyNumbers {

    private static final String UNIT = "(?:kgs?|kilos?|kilogram(?:me)?s?|lbs?|pounds?|kcals?|calories?|mgs?"
            + "|milligram(?:me)?s?|mcg|\u03bcg|microgram(?:me)?s?)(?![a-z])";
    private static final String NUMBER = "\\d++(?:[.,]\\d++)*+";
    /** With both ends of a range. */
    private static final Pattern MEASURED = Pattern.compile("(?<![\\d.,])(?:(" + NUMBER
            + ")\\s{0,3}(?:-|\u2013|\u2014|\\bto\\b)\\s{0,3})?(" + NUMBER + ")\\s{0,3}-?\\s{0,3}" + UNIT);
    private static final Pattern IN_WORDS = Pattern.compile("\\b(?:one|two|three|four|five|six|seven|eight|nine|ten"
            + "|eleven|twelve|[a-z]{3,5}teen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundred|thousand"
            + "|dozen|half|half a|few|several)[\\s-]{1,3}" + UNIT);

    private BodyNumbers() {
    }

    /** Whether the check saw all such numbers in these texts. */
    static boolean areReported(Stream<String> texts, List<Target> targets) {
        return texts.map(BodyNumbers::plain).allMatch(text -> areReported(text, targets));
    }

    private static boolean areReported(String text, List<Target> targets) {
        Matcher found = MEASURED.matcher(text);
        while (found.find()) {
            if (!isReported(found.group(1), targets) || !isReported(found.group(2), targets)) {
                return false;
            }
        }
        // Which number it is cannot be told, but there must be one.
        return !targets.isEmpty() || !IN_WORDS.matcher(text).find();
    }

    private static boolean isReported(String number, List<Target> targets) {
        return number == null || readings(number).anyMatch(
                reading -> targets.stream().anyMatch(target -> target.written().compareTo(reading) == 0));
    }

    /** 1,500 can be fifteen hundred or one and a half. */
    private static Stream<BigDecimal> readings(String number) {
        int last = Math.max(number.lastIndexOf('.'), number.lastIndexOf(','));
        BigDecimal whole = new BigDecimal(digits(number));
        return last < 0 ? Stream.of(whole)
                : Stream.of(whole, new BigDecimal(digits(number.substring(0, last)) + "." + number.substring(last + 1)));
    }

    private static String digits(String number) {
        return number.replaceAll("[.,]", "");
    }

    /** Lowercase, with the digits of every script as our own and without what is not seen. */
    private static String plain(String text) {
        StringBuilder plain = new StringBuilder(text.length());
        Normalizer.normalize(text, Normalizer.Form.NFKD).codePoints()
                .filter(c -> Character.getType(c) != Character.FORMAT)
                .forEach(c -> plain.appendCodePoint(Character.isDigit(c) ? '0' + Character.digit(c, 10) : c));
        return plain.toString().toLowerCase(Locale.ROOT);
    }
}
