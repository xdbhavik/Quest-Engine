package com.questengine.planning;

import com.questengine.blueprint.StartingLevel;
import com.questengine.planning.Screened.Private;
import com.questengine.planning.Screened.Shareable;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A request that holds nothing personal, so that its plan may be shared (tasks 2.2.4 and 2.2.10). {@link #screen} is
 * the only way to get one, and the shared cache takes nothing else. What it holds is all that a shared plan may be
 * generated from.
 */
public final class ShareableRequest {

    /** (P) */
    static final int MAX_TOPIC = 80;
    /** Stands for no wish about the language. */
    static final String ANY_LANGUAGE = "any";

    private static final Pattern LANGUAGE = Pattern.compile("en(-[A-Za-z]{2})?", Pattern.CASE_INSENSITIVE);

    private final String topic;
    private final StartingLevel level;
    private final String language;
    private final PlanCost cost;

    private ShareableRequest(String topic, StartingLevel level, String language, PlanCost cost) {
        this.topic = topic;
        this.level = level;
        this.language = language;
        this.cost = cost;
    }

    /** When in doubt the answer is private. The first rule that fails is the one reported. */
    public static Screened<ShareableRequest> screen(PlanRequest request) {
        if (request.freeText() != null && !request.freeText().isBlank()) {
            return new Private<>(PrivateReason.FREE_TEXT);
        }
        if (request.topic() == null || request.topic().isBlank() || request.level() == null
                || request.cost() == null) {
            return new Private<>(PrivateReason.INCOMPLETE);
        }
        String topic = request.topic().strip();
        if (topic.length() > MAX_TOPIC) {
            return new Private<>(PrivateReason.TOO_LONG);
        }
        Optional<PrivateReason> problem = SharingRules.checkTopic(topic);
        if (problem.isPresent()) {
            return new Private<>(problem.get());
        }
        String language = ANY_LANGUAGE;
        if (request.language() != null) {
            if (!isEnglish(request.language())) {
                return new Private<>(PrivateReason.LANGUAGE);
            }
            language = request.language().length() == 2 ? "en"
                    : "en-" + request.language().substring(3).toUpperCase(Locale.ROOT);
        }
        // Only ASCII is left by now, so case and spaces are all there is to normalise.
        return new Shareable<>(new ShareableRequest(topic.toLowerCase(Locale.ROOT).replaceAll(" +", " "),
                request.level(), language, request.cost()));
    }

    /** English, with a country that exists. */
    static boolean isEnglish(String language) {
        return LANGUAGE.matcher(language).matches() && (language.length() == 2
                || Locale.getISOCountries(Locale.IsoCountryCode.PART1_ALPHA2)
                        .contains(language.substring(3).toUpperCase(Locale.ROOT)));
    }

    /** Exactly what others would see: in lowercase, with single spaces. Show this before anything is shared. */
    public String topic() {
        return topic;
    }

    public StartingLevel level() {
        return level;
    }

    /** {@code en}, {@code en-GB} and the like, or {@code any}. */
    public String language() {
        return language;
    }

    public PlanCost cost() {
        return cost;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ShareableRequest that && topic.equals(that.topic) && level == that.level
                && language.equals(that.language) && cost == that.cost;
    }

    @Override
    public int hashCode() {
        return Objects.hash(topic, level, language, cost);
    }

    /** The topic must never reach a log. */
    @Override
    public String toString() {
        return "ShareableRequest[***]";
    }
}
