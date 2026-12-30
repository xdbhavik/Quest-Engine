package com.questengine.planning;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Reads a text for the signs in {@link HealthWords}, also where a word is broken up, spelled out or written with digits.
 * The rules for sharing and the safety review (tasks 2.2.10 and 2.5.2) read with this, so that they never disagree about
 * what a sign is. A word that is no sign proves nothing.
 */
final class HealthReading {

    private static final Pattern WORD = Pattern.compile("[a-z0-9]+");
    private static final Pattern LETTERS = Pattern.compile("[a-z]{2,}");
    /** One word broken up, such as {@code di-et}. */
    private static final Pattern BROKEN_WORD = Pattern.compile("[a-z0-9]++(?:[-.'_*/][a-z0-9]++)++");
    /** One word spelled out, such as {@code d i e t}. */
    private static final Pattern SPELLED_WORD = Pattern.compile("\\b[a-z](?:[^a-z0-9]{1,3}[a-z]\\b){2,}+");
    /** Accents and characters that are not seen. */
    private static final Pattern UNSEEN = Pattern.compile("[\\p{M}\\p{Cf}]+");

    private HealthReading() {
    }

    /**
     * Whether anything in the text may be about health, which is enough to keep it private.
     *
     * @param topic whether it is what a user wants to learn, where also words like {@code running} count
     */
    static boolean hasSign(String text, boolean topic) {
        String lower = text.toLowerCase(Locale.ROOT);
        // Input and output, not a person.
        List<String> words = find(WORD, lower.replaceAll("\\bi/o\\b", "io")).toList();
        return readings(words, lower).anyMatch(word -> HealthWords.isHealth(word, topic))
                || HealthWords.isHealth(words, topic) || HealthWords.isHealth(asLetters(words), topic);
    }

    /**
     * Whether a request is about health whatever a model says of it. The words that only mean health as a goal do not
     * count, or running Docker would be exercise. The text may hold any characters.
     */
    static boolean isCertain(String request) {
        String plain = UNSEEN.matcher(Normalizer.normalize(request, Normalizer.Form.NFKD)).replaceAll("");
        return hasSign(plain, false);
    }

    /** The words as they are, those broken up put together again, and those with digits read as letters. */
    private static Stream<String> readings(List<String> words, String lower) {
        List<String> all = new ArrayList<>(words);
        Stream.concat(find(BROKEN_WORD, lower), find(SPELLED_WORD, lower))
                .map(broken -> broken.replaceAll("[^a-z0-9]", ""))
                .forEach(all::add);
        return all.stream().flatMap(word -> {
            if (word.chars().noneMatch(c -> c <= '9') || word.chars().allMatch(c -> c <= '9')) {
                return Stream.of(word);
            }
            String letters = asLetters(word);
            return Stream.concat(Stream.of(word, letters.replace('1', 'i'), letters.replace('1', 'l')),
                    // The unit of 10kg.
                    find(LETTERS, word));
        });
    }

    private static String asLetters(String word) {
        return word.replace('0', 'o').replace('3', 'e').replace('4', 'a').replace('5', 's').replace('7', 't');
    }

    /** For phrases, where a word of digits only stays a number. */
    private static List<String> asLetters(List<String> words) {
        return words.stream()
                .map(word -> word.chars().allMatch(c -> c <= '9') ? word : asLetters(word).replace('1', 'i'))
                .toList();
    }

    private static Stream<String> find(Pattern pattern, String text) {
        return pattern.matcher(text).results().map(MatchResult::group);
    }
}
