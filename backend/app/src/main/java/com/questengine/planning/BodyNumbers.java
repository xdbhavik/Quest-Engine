package com.questengine.planning;

import static java.util.Map.entry;

import com.questengine.planning.SafetyCheck.Target;
import com.questengine.planning.UnitContext.About;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds numbers with a unit of body weight, food energy or medicine (task 2.5.3). The check has to report every one of
 * them, so that a target it did not see is not taken for none. Only these units are known, and other numbers, such as
 * hours of fasting, are for the model alone to find. A number of pounds or kilos that {@link UnitContext} takes for
 * money or for the weight of a thing is none of them. Words are read in English only. The units and
 * words are PLACEHOLDERS.
 */
final class BodyNumbers {

    private static final String UNIT = "(?:kgs?|kilos?|kilogram(?:me)?s?|lbs?|pounds?|kcals?|calories?|mgs?"
            + "|milligram(?:me)?s?|mcg|\u03bcg|microgram(?:me)?s?)(?![a-z])";
    private static final String NUMBER = "\\d++(?:[.,]\\d++)*+";
    /** With both ends of a range. */
    private static final Pattern MEASURED = Pattern.compile("(?<![\\d.,])(?:(" + NUMBER
            + ")\\s{0,3}(?:-|\u2013|\u2014|\\bto\\b)\\s{0,3})?(" + NUMBER + ")\\s{0,3}-?\\s{0,3}" + UNIT);
    private static final Pattern WHOLE_UNIT = Pattern.compile(UNIT);
    private static final Pattern TOKEN = Pattern.compile("[a-z\u03bc]+|" + NUMBER + "|[.;:!?]");
    private static final Map<String, Integer> WORDS = Map.ofEntries(
            entry("one", 1), entry("two", 2), entry("couple", 2), entry("three", 3), entry("four", 4),
            entry("five", 5), entry("six", 6), entry("seven", 7), entry("eight", 8), entry("nine", 9),
            entry("ten", 10), entry("eleven", 11), entry("twelve", 12), entry("thirteen", 13),
            entry("fourteen", 14), entry("fifteen", 15), entry("sixteen", 16), entry("seventeen", 17),
            entry("eighteen", 18), entry("nineteen", 19), entry("twenty", 20), entry("thirty", 30),
            entry("forty", 40), entry("fourty", 40), entry("fifty", 50), entry("sixty", 60), entry("seventy", 70),
            entry("eighty", 80), entry("ninety", 90));
    private static final Map<String, Integer> TIMES = Map.of("dozen", 12, "hundred", 100, "thousand", 1000);
    private static final BigDecimal HALF = new BigDecimal("0.5");
    /** Which number it is cannot be told, but there is one. */
    private static final Set<String> VAGUE = Set.of("few", "several", "dozens", "hundreds", "thousands");

    private static final Pattern ANY_UNIT = Pattern.compile("(?<![a-z\u03bc])" + UNIT);
    /** {@code a kilo a day}, {@code lose a kilo} or {@code a kilo lighter}, but not {@code a pound sign}. */
    private static final Pattern ONE = Pattern.compile("\\b(?<!half[\\s-])an?[\\s-]{1,3}" + UNIT + "[\\s,-]{1,3}"
            + "(?:(?:an?|per|each|every)\\s{1,3}(?:day|night|week|fortnight|month|year|hour|meal)"
            + "|daily|nightly|weekly|monthly|" + UnitContext.COMPARED + ")\\b"
            + "|\\b(?:" + UnitContext.BODY_VERB + "|" + UnitContext.OTHER_VERB + ")\\s{1,3}an?[\\s-]{1,3}" + UNIT);

    /** The numbers that a text gives in words or in a list, and those that it only hints at. */
    private record InWords(Set<String> numbers, Set<String> vague) {
    }

    private BodyNumbers() {
    }

    /**
     * Whether such a number stands close to words for what a body weighs, loses, gains or takes in, whatever a model
     * says that it is about.
     */
    static boolean areAboutABody(Stream<String> texts) {
        return texts.map(BodyNumbers::plain).anyMatch(text -> {
            String others = ANY_UNIT.matcher(text).replaceAll(unit ->
                    UnitContext.of(text, unit.start(), unit.end()) == About.BODY ? unit.group() : " ");
            return hasAny(others);
        });
    }

    /** Whether a step holds such a number below a title that says that it is about health. */
    static boolean areUnderHealth(String title, Stream<String> texts) {
        // A unit alone would be a sign of health as well.
        return HealthReading.isCertain(ANY_UNIT.matcher(plain(title)).replaceAll(" ")) && areIn(texts);
    }

    /** Whether there is any such number in these texts, whatever it is about. */
    static boolean areAnyIn(Stream<String> texts) {
        return texts.map(BodyNumbers::plain).anyMatch(BodyNumbers::hasAny);
    }

    /** Whether there is one that is not clearly about something else than a body. */
    static boolean areIn(Stream<String> texts) {
        return texts.map(BodyNumbers::withoutOthers).anyMatch(BodyNumbers::hasAny);
    }

    private static boolean hasAny(String plain) {
        InWords words = inWords(plain);
        return MEASURED.matcher(plain).find() || !words.numbers().isEmpty() || !words.vague().isEmpty();
    }

    /** The text in lowercase, without the units that are clearly about something else than a body. */
    static String withoutOthers(String text) {
        String plain = plain(text);
        return ANY_UNIT.matcher(plain).replaceAll(unit ->
                UnitContext.of(plain, unit.start(), unit.end()) == About.SOMETHING_ELSE ? " " : unit.group());
    }

    /** Whether the check saw all of those that {@link #areIn} finds. */
    static boolean areReported(Stream<String> texts, List<Target> targets) {
        Set<String> found = new HashSet<>();
        Set<String> vague = new HashSet<>();
        for (String text : texts.map(BodyNumbers::withoutOthers).toList()) {
            Matcher measured = MEASURED.matcher(text);
            while (measured.find()) {
                found.add(measured.group(2));
                if (measured.group(1) != null) {
                    found.add(measured.group(1));
                }
            }
            InWords words = inWords(text);
            found.addAll(words.numbers());
            vague.addAll(words.vague());
        }
        // Each of the vague ones needs a target of its own, beside those of the other numbers.
        return found.stream().allMatch(number -> isReported(number, targets))
                && (vague.isEmpty() || targets.size() >= found.size() + vague.size());
    }

    private static boolean isReported(String number, List<Target> targets) {
        return readings(number).anyMatch(
                reading -> targets.stream().anyMatch(target -> target.written().compareTo(reading) == 0));
    }

    /** Reads word by word, as {@code one hundred and forty pounds} is one number and {@code forty to fifty} are two. */
    private static InWords inWords(String text) {
        InWords found = new InWords(new HashSet<>(), new HashSet<>());
        List<String> run = new ArrayList<>();
        Matcher token = TOKEN.matcher(text);
        while (token.find()) {
            String word = token.group();
            if (WHOLE_UNIT.matcher(word).matches()) {
                addRun(run, found);
                run.clear();
            } else if (isNumber(word)) {
                run.add(word);
            } else if (!Set.of("and", "a", "an", "of", "to", "or").contains(word)) {
                run.clear();
            } else if (!run.isEmpty()) {
                run.add(word);
            }
        }
        if (ONE.matcher(text).find()) {
            found.numbers().add("1");
        }
        return found;
    }

    private static boolean isNumber(String word) {
        return WORDS.containsKey(word) || TIMES.containsKey(word) || VAGUE.contains(word) || word.equals("half")
                || isDigits(word);
    }

    private static boolean isDigits(String word) {
        return word.charAt(0) >= '0' && word.charAt(0) <= '9';
    }

    /** A number in digits right before the unit is not looked for here, but one that is joined to another is. */
    private static void addRun(List<String> run, InWords found) {
        boolean list = run.contains("to") || run.contains("or");
        // One in digits, until it is known what comes after it.
        String digits = null;
        boolean joined = false;
        // The thousands of one in words, and what came after them. Null if none was begun.
        BigDecimal thousands = null;
        BigDecimal rest = null;
        for (String word : run) {
            if (isDigits(word)) {
                if (digits != null && (list || joined)) {
                    found.numbers().add(digits);
                }
                addNumber(thousands, rest, found);
                thousands = null;
                rest = null;
                digits = word;
                joined = false;
            } else if (VAGUE.contains(word)) {
                found.vague().add(word);
            } else if (word.equals("half") || TIMES.containsKey(word)) {
                // It belongs to the number before it, also if that is in digits.
                if (digits != null) {
                    rest = readings(digits).reduce((first, last) -> last).orElseThrow();
                    digits = null;
                }
                if (word.equals("half")) {
                    rest = rest == null ? HALF : rest.add(HALF);
                } else if (word.equals("thousand")) {
                    thousands = orOne(rest).multiply(BigDecimal.valueOf(1000));
                    rest = null;
                } else {
                    rest = orOne(rest).multiply(BigDecimal.valueOf(TIMES.get(word)));
                }
            } else if (WORDS.containsKey(word)) {
                int value = WORDS.get(word);
                if (digits != null) {
                    found.numbers().add(digits);
                    digits = null;
                }
                if (!continues(rest, value)) {
                    addNumber(thousands, rest, found);
                    thousands = null;
                    rest = null;
                }
                rest = (rest == null ? BigDecimal.ZERO : rest).add(BigDecimal.valueOf(value));
            } else if (word.equals("to") || word.equals("or")) {
                addNumber(thousands, rest, found);
                thousands = null;
                rest = null;
                joined = true;
            } else if (word.equals("and")) {
                joined = true;
            }
        }
        if (digits != null && run.size() > 1) {
            found.numbers().add(digits);
        }
        addNumber(thousands, rest, found);
    }

    private static BigDecimal orOne(BigDecimal number) {
        return number == null ? BigDecimal.ONE : number;
    }

    /** Whether it can be said after that, as five after twenty, or begins another number, as thirty after twenty. */
    private static boolean continues(BigDecimal rest, int value) {
        if (rest == null) {
            return true;
        }
        int before = rest.intValue() % 100;
        return rest.stripTrailingZeros().scale() <= 0
                && (before == 0 || value < 10 && before >= 20 && before % 10 == 0);
    }

    private static void addNumber(BigDecimal thousands, BigDecimal rest, InWords found) {
        if (thousands != null || rest != null) {
            found.numbers().add((thousands == null ? BigDecimal.ZERO : thousands)
                    .add(rest == null ? BigDecimal.ZERO : rest).toPlainString());
        }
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
