package com.questengine.planning;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tells by the words around a unit such as {@code kilo} or {@code pounds} whether its number is about a body or about
 * something else (task 2.5.3): pounds are also money, and a bridge has a load. Words that only a body goes with count
 * for more than all others, if they stand close. A number that nothing is known of is unclear. The words are English and
 * PLACEHOLDERS.
 */
final class UnitContext {

    enum About {
        BODY, UNCLEAR, SOMETHING_ELSE
    }

    /** How far to look for the words of a sentence, in characters. */
    private static final int REACH = 120;
    /** How many words away from the number a word is still close. */
    private static final int CLOSE = 6;

    static final String BODY_VERB = "(?:lose|loses|losing|lost|shed|sheds|shedding|gain|gains|gaining|gained|eat|eats"
            + "|eating|ate|eaten|consum(?:e|es|ing|ed)|ingest(?:s|ing|ed)?|swallow(?:s|ing|ed)?|drink|drinks|drinking)";
    /** Also said of things and of money. */
    static final String OTHER_VERB = "(?:cut|cuts|cutting|drop|drops|dropping|dropped|put on|putting on|take off"
            + "|taking off|work off|working off)";
    static final String COMPARED = "(?:lighter|heavier|slimmer|thinner|skinnier|less|down|off)";

    /** Anywhere in the sentence. */
    private static final Pattern HEALTH = Pattern.compile("\\b(?:weight loss|fat loss|(?:lose|losing|gain|gaining) weight"
            + "|body ?weight|body ?fat|diet|dieting|fasting)\\b");
    private static final Pattern BODY = Pattern.compile("\\b(?:" + BODY_VERB + "|intake|dose|doses|dosage"
            + "|(?:my|your|his|her|our|their) (?:own )?body|(?:take|taking) in|liv(?:e|ing) on)\\b");
    private static final Pattern MAYBE_BEFORE = Pattern.compile("\\b(?:" + OTHER_VERB + "|" + COMPARED
            + "|(?<!profit (?:and|or|&) )loss|down to|(?:target|goal|ideal) weight|weigh|weighing|reach|reaching)\\b");
    private static final Pattern MAYBE_AFTER = Pattern.compile("\\b(?:" + COMPARED + "|loss)\\b");
    private static final Pattern TAKE = Pattern.compile("\\b(?:take|takes|taking)\\b");
    private static final String MONEY_WORDS = "(?:sav(?:e|es|ed|ing|ings)|spend|spends|spending|spent"
            + "|costs?|costing|price[ds]?|pay|pays|paying|paid|payments?|earn(?:s|ed|ing|ings)?|budgets?|buy|buys|buying"
            + "|bought|sell|sells|selling|sold|worth|rais(?:e|es|ed|ing)|fund(?:s|ed|ing)?|invest(?:s|ed|ing|ments?)?"
            + "|invoices?|salary|wages?|rent|profits?|debts?|loans?|income|revenue|cash|money|fees?|deposits?|sterling"
            + "|bills?|tax|taxes|bank|donat(?:e|es|ed|ing|ions?)|owes?|owed|ask for|asking for)\\b";
    private static final Pattern MONEY = Pattern.compile("\\b" + MONEY_WORDS + "|\u00a3");
    private static final String THING_WORDS = "(?:bridges?|shelf|shelves|beams?|cranes?|trucks?|lorry"
            + "|lorries|vans?|trailers?|ropes?|hooks?|hoists?|loads?|payloads?|cargo|freight|parcels?|packages?|luggage"
            + "|baggage|suitcases?|backpacks?|rucksacks?|drones?|robots?|batter(?:y|ies)|bikes?|bicycles?|frames?"
            + "|laptops?|machines?|furniture|tables?|chairs?|balls?|bricks?|rocks?|flour|sugar|salt|rice|pasta"
            + "|potato(?:es)?|apples?|vegetables?|fruit|dough|bread|butter|cheese|coffee|cement|concrete|sand|gravel"
            + "|steel|metal|soil|compost|clay|plaster|paint|wool|yarn|wood|coal|wax|soap)\\b";
    private static final Pattern THINGS = Pattern.compile("\\b" + THING_WORDS);
    /** The number is of just that: {@code 2 kilos of potatoes}, {@code a 2 kg ball}, {@code 500 pounds in savings}. */
    private static final Pattern THING_AFTER = Pattern.compile("^[\\s-]{1,3}(?:of\\s{1,3}(?:[a-z]+\\s{1,3})?)?"
            + THING_WORDS);
    private static final Pattern MONEY_AFTER = Pattern.compile("^\\s{1,3}(?:(?:of|in)\\s{1,3}(?:[a-z]+\\s{1,3})?)?"
            + MONEY_WORDS);
    /** {@code cut costs by 500 pounds} or {@code make the bike 2 kg lighter}. */
    private static final Pattern OBJECT_BEFORE = Pattern.compile("\\b(?:" + THING_WORDS + "|(?:costs?|spending|bills?"
            + "|budget|debts?|rent|fees?|prices?)\\b)\\s{1,3}(?:(?:by|of|to|is)\\s{1,3})?[\\d.,]++[\\s-]{0,3}$");
    /** {@code 2 a kilo} says what a kilo costs. */
    private static final Pattern PRICE = Pattern.compile("(?:\\d|\\b(?:one|two|three|four|five|six|seven|eight|nine|ten))"
            + "\\s{1,3}an?\\s{1,3}$");
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?]\\s|[;\\n]");
    private static final Pattern CLAUSE_END = Pattern.compile("[,.;!?\\n]|\\band\\b");
    private static final Pattern WORD_BEFORE = Pattern.compile("(?:\\S+\\s+){0," + CLOSE + "}\\S*$");
    private static final Pattern WORD_AFTER = Pattern.compile("^\\S*(?:\\s+\\S+){0," + CLOSE + "}");

    private UnitContext() {
    }

    /**
     * @param text  in lowercase
     * @param start where the unit begins
     * @param end   where it ends
     */
    static About of(String text, int start, int end) {
        String unit = text.substring(start, end);
        if (unit.startsWith("kcal") || unit.startsWith("cal")) {
            return About.BODY;
        }
        String before = sentenceBefore(text, start);
        String after = first(text.substring(end, Math.min(text.length(), end + REACH)), SENTENCE_END);
        String near = close(WORD_BEFORE, before);
        String next = close(WORD_AFTER, first(after, CLAUSE_END));
        boolean medicine = unit.startsWith("m") || unit.startsWith("\u03bc");
        if (HEALTH.matcher(before + unit + after).find() || BODY.matcher(near).find() || BODY.matcher(next).find()
                || medicine && TAKE.matcher(near).find()) {
            return About.BODY;
        }
        if (medicine) {
            return About.UNCLEAR;
        }
        boolean pounds = unit.startsWith("pound");
        boolean isOfThat = THING_AFTER.matcher(after).find() || pounds && MONEY_AFTER.matcher(after).find()
                || OBJECT_BEFORE.matcher(before).find() || PRICE.matcher(before).find();
        boolean maybe = MAYBE_BEFORE.matcher(near).find() || MAYBE_AFTER.matcher(next).find();
        if (pounds && MONEY.matcher(before + unit + after).find()
                || THINGS.matcher(before + unit + after).find() || PRICE.matcher(before).find()) {
            // Bread may be what a body goes without. Only if the number is of the bread itself is it not of a body.
            return maybe && !isOfThat ? About.UNCLEAR : About.SOMETHING_ELSE;
        }
        return maybe ? About.BODY : About.UNCLEAR;
    }

    private static String sentenceBefore(String text, int start) {
        String before = text.substring(Math.max(0, start - REACH), start);
        Matcher end = SENTENCE_END.matcher(before);
        int from = 0;
        while (end.find()) {
            from = end.end();
        }
        return before.substring(from);
    }

    private static String first(String text, Pattern end) {
        Matcher found = end.matcher(text);
        return found.find() ? text.substring(0, found.start()) : text;
    }

    private static String close(Pattern words, String text) {
        Matcher found = words.matcher(text);
        return found.find() ? found.group() : "";
    }
}
