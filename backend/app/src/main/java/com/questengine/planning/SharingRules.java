package com.questengine.planning;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The text rules for sharing (task 2.2.10). They look for signs of contact details, of a person writing about
 * themselves, of health and of other languages, and refuse what they cannot read. They are lists and patterns, so they
 * refuse much that is harmless, which only costs a reuse, and they are not proof: above all they cannot tell a person's
 * name from any other word. The user is shown the exact topic for that reason.
 *
 * <p>The word lists are PLACEHOLDERS. Add to them freely; removing a word needs a reason.
 */
final class SharingRules {

    private static final Pattern TOPIC = Pattern.compile("[A-Za-z0-9 +#.,'&/()-]*[A-Za-z][A-Za-z0-9 +#.,'&/()-]*");
    private static final Pattern PLAN_TEXT = Pattern.compile("[\\x20-\\x7E\\r\\n\\t]*");

    // Contact details and links. All patterns here run on lowercase text.
    private static final Pattern LINK = Pattern.compile("(?:https?|ftp|mailto|tel|sms)\\s*:|://|\\bwww\\b");
    private static final Pattern DOTTED = Pattern.compile("[a-z0-9-]++(?:\\.[a-z0-9-]++)++");
    private static final Pattern SPACED_DOMAIN = Pattern.compile(
            "[a-z0-9]\\s*(?:\\.|[(\\[{]?\\s*\\bdot\\b\\s*[)\\]}]?)\\s*"
                    + "(?:com|org|net|edu|gov|biz|info|io|dev|app|ly|gg|co\\s*\\.?\\s*uk)\\b");
    /** The platform, when it cannot be read as the end of a name. */
    private static final Pattern DOT_NET = Pattern.compile(
            "(^|[(]|c# |\\b(?:learn|asp|vb|advanced|modern|microsoft|with|using|in|for|the|and|to|of) )\\.net\\b");
    private static final Pattern IP_ADDRESS = Pattern.compile("\\d{1,3}(?:\\.\\d{1,3}){3}");
    /** Seven digits or more, whatever separates them: a telephone or account number, or a date of birth. */
    private static final Pattern LONG_NUMBER = Pattern.compile("\\d(?:[^a-z0-9]{0,3}\\d){6}");
    private static final Pattern EMAIL = Pattern.compile("[^\\s/?&=@]@[a-z0-9-]+\\.[a-z]");
    private static final List<String> DIGITS =
            List.of("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine");
    private static final Set<String> NOT_DOMAINS =
            words("asp.net vb.net ado.net ml.net socket.io draw.io");
    /** Endings of file names, none of which is a top-level domain. */
    private static final Set<String> FILE_ENDINGS =
            words("js jsx ts tsx html css json java xml yml yaml txt csv sql cpp php exe jar");
    private static final Set<String> CONTACT_HOSTS =
            words("wa.me t.me m.me telegram.me api.whatsapp.com chat.whatsapp.com linktr.ee");

    private static final Set<String> PERSONAL =
            words("i im ive ill me my mine myself we weve our ours ourselves mr mrs dr");
    private static final Set<String> PERSONAL_TOPIC =
            words("son sons daughter daughters husband wife boyfriend girlfriend mom mum mommy mummy dad daddy named");

    /** Found anywhere in a word. */
    private static final Set<String> HEALTH_STEMS = words("""
            abortion addict alcohol allerg alzheim anorex antibiot arthrit asthma autism autistic bipolar bodybuild
            bulimi calori cancer chemother cholest cocaine contracept dementia depress detox diabet dietar dieti
            disabilit disease epilep fertility fitness glucose health hormon hyperten illness injur insomnia insulin
            medic meditat menopaus menstr mindful nicotin nutri obese obesity opioid overdos overweight physio pregnan
            psych schizo smoking starv steroid suicid surger surgic symptom testoster therap trauma underweight vaccin
            weightl weightt wellbeing wellness workout""");
    private static final Set<String> HEALTH_WORDS = words("""
            adhd aids anxiety anxious bmi blood burnout cardio clinic covid dental dentist diet diets disorder disorders
            doctor doctors dosage dose drug drugs fasting fat fats flu grief gym hiv hospital hospitals ivf keto kg kgs
            kidney lb lbs liver muscle muscles nurse nursing ocd pain painful pains pilates pill pills ptsd rehab sex
            sexual sexuality sick sickness slim slimming smoke sober sobriety tumor tumour vape vaping vitamin vitamins
            weight yoga
            abnehmen adelgazar afvallen bajar dieta dimagrire gesund gesundheit maigrir peso regime salud salute sante
            """);
    /** Ordinary words in a plan about something else, but a sign of health as a goal. */
    private static final Set<String> HEALTH_TOPIC = words("""
            abs birth breathing cure curing cycling diagnose diagnosis eat eating exercise exercises exercising
            flexibility heal healing heart jogging kilo kilos lose losing marathon meal meals mental mentally patient
            patients plank posture pounds protein pullup pullups pushup pushups recovery run runner running skinny sleep
            sleeping squat squats stamina strength stress stretches stretching stroke supplement supplements swim
            swimming thin thinner treatment virus weights""");

    /** Common words of other languages that English does not use, so that a topic in plain letters is noticed too. */
    private static final Set<String> NOT_ENGLISH = words("""
            aprender para como el la los las del una por que hacer mejorar
            apprendre avec pour dans une les des du est faire comment
            lernen und der das ist nicht wie ein eine zu fur machen
            imparare il che di sono della come fare
            leren het een voor hoe van
            aprenda fazer uma nao dos
            lara att och laere hvordan jak nauka uczyc
            seekhna seekho kaise kare karna hai belajar untuk yang cara""");

    private static final Pattern WORD = Pattern.compile("[a-z0-9]+");
    private static final Pattern LETTERS = Pattern.compile("[a-z]{2,}");
    /** One word broken up, such as {@code di-et}. */
    private static final Pattern BROKEN_WORD = Pattern.compile("[a-z0-9]++(?:[-.'_*/][a-z0-9]++)++");
    /** One word spelled out, such as {@code d i e t}. */
    private static final Pattern SPELLED_WORD = Pattern.compile("\\b[a-z](?:[^a-z0-9]{1,3}[a-z]\\b){2,}+");

    private SharingRules() {
    }

    /** Why this topic, cleaned of outer spaces, is not shared. Empty if no rule objects. */
    static Optional<PrivateReason> checkTopic(String topic) {
        return TOPIC.matcher(topic).matches() ? check(topic, true) : Optional.of(PrivateReason.CHARACTERS);
    }

    /** The same for a text of a generated plan, which may hold line breaks and common punctuation. */
    static Optional<PrivateReason> checkPlanText(String text) {
        String plain = plainPunctuation(text);
        return PLAN_TEXT.matcher(plain).matches() ? check(plain, false) : Optional.of(PrivateReason.CHARACTERS);
    }

    /** For a resource's address, which has passed the URL rule. The numbers in it are nearly always page IDs. */
    static Optional<PrivateReason> checkUrl(String url) {
        String host = URI.create(url).getRawAuthority().toLowerCase(Locale.ROOT).replaceFirst(":\\d*$", "")
                .replaceFirst("^www\\.", "");
        if (CONTACT_HOSTS.contains(host)) {
            return Optional.of(PrivateReason.CONTACT);
        }
        String decoded = decode(url);
        if (decoded == null || !PLAN_TEXT.matcher(decoded).matches()) {
            return Optional.of(PrivateReason.CHARACTERS);
        }
        String lower = decoded.toLowerCase(Locale.ROOT);
        if (EMAIL.matcher(lower).find()) {
            return Optional.of(PrivateReason.CONTACT);
        }
        return find(WORD, lower).anyMatch(word -> isHealth(word, false))
                ? Optional.of(PrivateReason.HEALTH) : Optional.empty();
    }

    private static Optional<PrivateReason> check(String text, boolean topic) {
        String lower = text.toLowerCase(Locale.ROOT);
        if (holdsContact(lower)) {
            return Optional.of(PrivateReason.CONTACT);
        }
        // Input and output, not a person.
        List<String> words = find(WORD, lower.replaceAll("\\bi/o\\b", "io")).toList();
        if (readings(words, lower).anyMatch(word -> isHealth(word, topic))) {
            return Optional.of(PrivateReason.HEALTH);
        }
        if (words.stream().anyMatch(word -> PERSONAL.contains(word) || topic && PERSONAL_TOPIC.contains(word))) {
            return Optional.of(PrivateReason.PERSONAL);
        }
        return words.stream().anyMatch(NOT_ENGLISH::contains)
                ? Optional.of(PrivateReason.LANGUAGE) : Optional.empty();
    }

    private static boolean holdsContact(String lower) {
        String text = DOT_NET.matcher(lower).replaceAll("$1dotnet");
        return text.indexOf('@') >= 0
                || LINK.matcher(text).find()
                || IP_ADDRESS.matcher(text).find()
                || LONG_NUMBER.matcher(withDigits(text)).find()
                || find(DOTTED, text).anyMatch(SharingRules::isDomain)
                || SPACED_DOMAIN.matcher(withoutKnownNames(text)).find();
    }

    private static boolean isDomain(String dotted) {
        if (NOT_DOMAINS.contains(dotted)) {
            return false;
        }
        String[] labels = dotted.split("\\.");
        String last = labels[labels.length - 1];
        // A number, such as a version, or an abbreviation, such as e.g.
        if (last.length() < 2 || !Character.isLetter(last.charAt(0))) {
            return false;
        }
        return labels.length > 2 || !FILE_ENDINGS.contains(last);
    }

    private static String withoutKnownNames(String text) {
        return DOTTED.matcher(text)
                .replaceAll(found -> NOT_DOMAINS.contains(found.group()) ? "name" : found.group());
    }

    /** Digits written as words are digits. */
    private static String withDigits(String text) {
        return WORD.matcher(text).replaceAll(found -> {
            int digit = DIGITS.indexOf(found.group());
            return digit < 0 ? found.group() : Integer.toString(digit);
        });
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
            String letters = word.replace('0', 'o').replace('3', 'e').replace('4', 'a').replace('5', 's')
                    .replace('7', 't');
            return Stream.concat(Stream.of(word, letters.replace('1', 'i'), letters.replace('1', 'l')),
                    // The unit of 10kg.
                    find(LETTERS, word));
        });
    }

    private static boolean isHealth(String word, boolean topic) {
        return HEALTH_WORDS.contains(word) || topic && HEALTH_TOPIC.contains(word)
                || HEALTH_STEMS.stream().anyMatch(word::contains);
    }

    /** The punctuation that generated text uses, as its ASCII form. Any other such character stays and is refused. */
    private static String plainPunctuation(String text) {
        return text.replace('\u2018', '\'').replace('\u2019', '\'').replace('\u201C', '"').replace('\u201D', '"')
                .replace('\u2013', '-').replace('\u2014', '-').replace('\u2022', '-').replace('\u00D7', 'x')
                .replace("\u2026", "...").replace("\u2192", "->");
    }

    /** Null if it cannot be decoded, or is encoded so often that it looks like hiding. */
    private static String decode(String url) {
        String text = url;
        try {
            for (int i = 0; i < 3; i++) {
                String next = URLDecoder.decode(text, StandardCharsets.UTF_8);
                if (next.equals(text)) {
                    return text;
                }
                text = next;
            }
            return text.indexOf('%') < 0 ? text : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static Stream<String> find(Pattern pattern, String text) {
        return pattern.matcher(text).results().map(MatchResult::group);
    }

    private static Set<String> words(String list) {
        return Arrays.stream(list.strip().split("\\s+")).collect(Collectors.toUnmodifiableSet());
    }
}
