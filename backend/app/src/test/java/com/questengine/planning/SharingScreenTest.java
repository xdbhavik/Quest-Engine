package com.questengine.planning;

import static com.questengine.planning.Plans.RESOURCE;
import static com.questengine.planning.Plans.node;
import static com.questengine.planning.Plans.plan;
import static com.questengine.planning.Plans.request;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.PlanBlueprint.PlanEdge;
import com.questengine.blueprint.PlanBlueprint.PlanNode;
import com.questengine.blueprint.PlanBlueprint.PlanResource;
import com.questengine.blueprint.ResourceCost;
import com.questengine.blueprint.ResourceKind;
import com.questengine.blueprint.StartingLevel;
import com.questengine.planning.Screened.Private;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What may be shared (tasks 2.2.4 and 2.2.10), against topics and plans that try to get through. */
class SharingScreenTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Learn C++|learn c++",
            "'  Learn   RUST '|learn rust",
            "C# and .NET|c# and .net",
            "ASP.NET Core 8|asp.net core 8",
            "Node.js & TypeScript|node.js & typescript",
            "Data structures, algorithms (DSA)|data structures, algorithms (dsa)",
            "File I/O in Python 3.12|file i/o in python 3.12",
            "ISO 27001|iso 27001",
            "Bake sourdough bread|bake sourdough bread",
            "Woodworking for beginners|woodworking for beginners",
            "Music theory|music theory",
            "HTTP and TCP/IP|http and tcp/ip",
    })
    void anOrdinaryTopicIsShareableAndShownAsItWillBeSeen(String topic, String shown) {
        ShareableRequest request = Plans.shareable(request(topic));

        assertThat(request.topic()).isEqualTo(shown);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Mail ann@example.com",
            "Learn Rust @ann",
            "ann at example dot com",
            "ann (at) example (dot) com",
            "example.com",
            "Learn at example .com",
            "Learn at example. com",
            "evil .net",
            "evil dot net",
            "bit.ly/abc",
            "Rust www example",
            "http://example",
            "Rust from 10.0.0.1",
            "evil.com.js",
            "Call 555 123 4567",
            "Call (555)-123-4567",
            "Call 5.5.5.1.2.3.4",
            "Call five five five one two three four",
            "Born 12/04/1987",
            "Rust 123456789",
    })
    void contactDetailsAndLinksStayPrivate(String topic) {
        assertThat(reason(topic)).isIn(PrivateReason.CONTACT, PrivateReason.CHARACTERS);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Help my career",
            "I want to code",
            "I'm learning Rust",
            "im learning rust",
            "Teach me Rust",
            "Our startup",
            "Rust for husband",
            "Rust for Mr Smith",
    })
    void whatIsWrittenAboutAPersonStaysPrivate(String topic) {
        assertThat(reason(topic)).isEqualTo(PrivateReason.PERSONAL);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Lose 10 kg",
            "lose 10kg",
            "Lose weight",
            "WEIGHTLOSS",
            "weight-loss",
            "Healthy cooking",
            "Run a marathon",
            "Cope with anxiety",
            "Live with diabetes",
            "Prediabetes basics",
            "Mental strength",
            "Yoga",
            "An exercise routine",
            "Quit smoking",
            "Keto recipes",
            "Pregnancy planning",
            "w e i g h t control",
            "d.i.e.t plans",
            "di-et plans",
            "we1ght control",
            "hea1th tips",
            "d13t plans",
            "Bajar de peso",
    })
    void anythingNearHealthStaysPrivate(String topic) {
        assertThat(reason(topic)).isEqualTo(PrivateReason.HEALTH);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Aprender guitarra", "Apprendre le piano", "Gitarre lernen", "Imparare a cucinare"})
    void aTopicInAnotherLanguageStaysPrivate(String topic) {
        assertThat(reason(topic)).isEqualTo(PrivateReason.LANGUAGE);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Learn\u200bRust",
            "Learn\u00a0Rust",
            "Learn\nRust",
            "Learn\u0000Rust",
            "Learn \u202eRust",
            "Learn\u2028Rust",
            "Le\u00adarn Rust",
            "\ufeffLearn Rust",
            "L\u0435arn Rust",
            "\uff2cearn Rust",
            "Learn caf\u00e9 cooking",
            "\u0939\u093f\u0928\u094d\u0926\u0940",
            "Learn Rust \ud83d\ude00",
            "Learn Rust \ud83d",
            "Learn <b>Rust</b>",
            "Learn Rust; DROP TABLE",
            "Learn_Rust",
            "Learn \"Rust\"",
            "12 + 34",
            "...",
    })
    void charactersTheChecksCannotReadStayPrivate(String topic) {
        assertThat(reason(topic)).isEqualTo(PrivateReason.CHARACTERS);
    }

    @Test
    void theLengthLimitCountsTheTopicWithoutOuterSpaces() {
        String longest = "x".repeat(ShareableRequest.MAX_TOPIC);

        assertThat(reason("  " + longest + "  ")).isNull();
        assertThat(reason(longest + "x")).isEqualTo(PrivateReason.TOO_LONG);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", "\n"})
    void aMissingTopicIsNotShareable(String topic) {
        assertThat(reason(topic)).isEqualTo(PrivateReason.INCOMPLETE);
    }

    @Test
    void anyFreeTextKeepsTheRequestPrivateHoweverHarmless() {
        assertThat(reason(new PlanRequest("Learn Rust", StartingLevel.BEGINNER, "en", PlanCost.ANY, "evenings")))
                .isEqualTo(PrivateReason.FREE_TEXT);
        assertThat(reason(new PlanRequest("Learn Rust", StartingLevel.BEGINNER, "en", PlanCost.ANY, " \n")))
                .isNull();
    }

    @Test
    void theStructuredConstraintsMustBeThere() {
        assertThat(reason(new PlanRequest("Learn Rust", null, "en", PlanCost.ANY, null)))
                .isEqualTo(PrivateReason.INCOMPLETE);
        assertThat(reason(new PlanRequest("Learn Rust", StartingLevel.BEGINNER, "en", null, null)))
                .isEqualTo(PrivateReason.INCOMPLETE);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "NULL", value = {"NULL, any", "en, en", "EN, en", "en-gb, en-GB", "en-US, en-US"})
    void aLanguageIsEnglishOrNotGiven(String language, String kept) {
        assertThat(Plans.shareable(inLanguage(language)).language()).isEqualTo(kept);
    }

    @ParameterizedTest
    @ValueSource(strings = {"es", "de-DE", "en-ZZ", "en-GB-x-ann", "english", "", "any", "en_GB", "ann@example.com"})
    void anyOtherLanguageOrTagStaysPrivate(String language) {
        assertThat(reason(inLanguage(language))).isEqualTo(PrivateReason.LANGUAGE);
    }

    /** So the cache cannot be handed anything that was not screened. */
    @Test
    void screeningIsTheOnlyWayToGetAShareableRequestOrPlan() {
        for (Class<?> type : List.of(ShareableRequest.class, ShareablePlan.class)) {
            assertThat(Arrays.stream(type.getDeclaredConstructors())
                    .allMatch(constructor -> Modifier.isPrivate(constructor.getModifiers()))).isTrue();
            assertThat(Modifier.isFinal(type.getModifiers())).isTrue();
            assertThat(Arrays.stream(type.getDeclaredFields())
                    .allMatch(field -> Modifier.isFinal(field.getModifiers()))).isTrue();
        }
    }

    @Test
    void neitherARequestNorAPlanPrintsWhatItHolds() {
        assertThat(request("Learn Rust").toString() + Plans.shareable(request("Learn Rust"))
                + ShareableRequest.screen(request("Learn Rust")) + ShareablePlan.screen(plan()))
                .doesNotContainIgnoringCase("rust").doesNotContain("game");
    }

    @Test
    void anOrdinaryPlanIsShareableUnchanged() {
        assertThat(Plans.shareable(plan()).blueprint()).isEqualTo(plan());
    }

    /** Each text of a plan is a way in. */
    static Stream<Function<String, PlanBlueprint>> everyTextOfAPlan() {
        return Stream.of(
                text -> plan(node("k", text, "d", "l", RESOURCE)),
                text -> plan(node("k", "t", text, "l", RESOURCE)),
                text -> plan(node("k", "t", "d", text, RESOURCE)),
                text -> plan(node("k", "t", "d", "l", titled(text))));
    }

    @ParameterizedTest
    @MethodSource("everyTextOfAPlan")
    void everyTextOfAPlanIsChecked(Function<String, PlanBlueprint> with) {
        assertThat(reason(with.apply("Fine words"))).isNull();
        assertThat(reason(with.apply("Write to ann@example.com"))).isEqualTo(PrivateReason.CONTACT);
        assertThat(reason(with.apply("See https://example.com/x"))).isEqualTo(PrivateReason.CONTACT);
        assertThat(reason(with.apply("Visit example.org"))).isEqualTo(PrivateReason.CONTACT);
        assertThat(reason(with.apply("Call +1 (555) 123-4567"))).isEqualTo(PrivateReason.CONTACT);
        assertThat(reason(with.apply("This suits my job"))).isEqualTo(PrivateReason.PERSONAL);
        assertThat(reason(with.apply("Ask a doctor first"))).isEqualTo(PrivateReason.HEALTH);
        assertThat(reason(with.apply("Manage your diabetes"))).isEqualTo(PrivateReason.HEALTH);
        assertThat(reason(with.apply("Aprender las notas"))).isEqualTo(PrivateReason.LANGUAGE);
        assertThat(reason(with.apply("Hid\u200bden"))).isEqualTo(PrivateReason.CHARACTERS);
        assertThat(reason(with.apply("Caf\u00e9"))).isEqualTo(PrivateReason.CHARACTERS);
        assertThat(reason(with.apply("x".repeat(2001)))).isEqualTo(PrivateReason.TOO_LONG);
    }

    @ParameterizedTest
    @CsvSource({"diet, HEALTH", "my-plan, PERSONAL", "call-555-123-4567, CONTACT", "Ann, INCOMPLETE",
            "a b, INCOMPLETE", "'', INCOMPLETE"})
    void theKeysOfAPlanAreTextsToo(String key, PrivateReason reason) {
        assertThat(reason(plan(node(key, "t", "d", "l", RESOURCE)))).isEqualTo(reason);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com/guide",
            "http://example.com:8080/questions/11227809?tab=1#top",
            "https://en.wikipedia.org/wiki/C%2B%2B",
    })
    void aLinkIsAllowedAsTheAddressOfAResource(String url) {
        assertThat(reason(plan(node("k", "t", "d", "l", at(url))))).isNull();
    }

    @ParameterizedTest
    @CsvSource({
            "https://ann:secret@example.com/, INCOMPLETE",
            "https://ann@example.com/, INCOMPLETE",
            "javascript:alert(1), INCOMPLETE",
            "ftp://example.com/x, INCOMPLETE",
            "mailto:ann@example.com, INCOMPLETE",
            "example.com, INCOMPLETE",
            "https://example.com/?to=ann@example.com, CONTACT",
            "https://example.com/?to=ann%40example.com, CONTACT",
            "https://example.com/?to=ann%2540example.com, CONTACT",
            "https://wa.me/15551234567, CONTACT",
            "https://www.T.me/ann, CONTACT",
            "https://example.com/weight-loss, HEALTH",
            "https://example.com/caf%C3%A9, CHARACTERS",
    })
    void anAddressThatSaysMoreThanWhereAPageIsStaysPrivate(String url, PrivateReason reason) {
        assertThat(reason(plan(node("k", "t", "d", "l", at(url))))).isEqualTo(reason);
    }

    @Test
    void aResourceInAnotherLanguageOrWithAMadeUpOneStaysPrivate() {
        for (String language : List.of("es", "Ann Smith", "")) {
            assertThat(reason(plan(node("k", "t", "d", "l", new PlanResource(ResourceKind.DOC,
                    "https://example.com", "Guide", ResourceCost.FREE, language, null)))))
                    .isEqualTo(PrivateReason.LANGUAGE);
        }
    }

    @Test
    void aPlanWithSomethingMissingOrALinkToNowhereStaysPrivate() {
        PlanNode node = node("k", "t", "d", "l", RESOURCE);
        List<PlanBlueprint> plans = Arrays.asList(
                null,
                new PlanBlueprint(null, List.of()),
                new PlanBlueprint(List.of(), List.of()),
                new PlanBlueprint(Collections.singletonList(null), List.of()),
                new PlanBlueprint(List.of(node), null),
                new PlanBlueprint(List.of(node), Collections.singletonList(null)),
                new PlanBlueprint(List.of(node), List.of(new PlanEdge("k", "ann-smith"))),
                new PlanBlueprint(List.of(node), List.of(new PlanEdge(null, "k"))),
                plan(node("k", null, "d", "l", RESOURCE)),
                plan(node("k", "t", "d", null, RESOURCE)),
                plan(node("k", "t", "d", "l", at(null))),
                new PlanBlueprint(List.of(new PlanNode("k", "t", "d", 1, 1, true, null, List.of())), List.of()));

        assertThat(plans).allSatisfy(plan -> assertThat(reason(plan)).isEqualTo(PrivateReason.INCOMPLETE));
    }

    @Test
    void textMadeToBeSlowIsCheckedQuickly() {
        for (String part : List.of("-", ".", "a.", "a-", "1 ", "a ", "dot ", "( ", " ", "a", "1", "c# ")) {
            String text = "x" + part.repeat(1999 / part.length());

            assertTimeoutPreemptively(Duration.ofSeconds(2), () -> SharingRules.checkPlanText(text), part);
        }
    }

    private static PlanRequest inLanguage(String language) {
        return new PlanRequest("Learn Rust", StartingLevel.BEGINNER, language, PlanCost.ANY, null);
    }

    private static PlanResource titled(String title) {
        return new PlanResource(ResourceKind.DOC, "https://example.com", title, ResourceCost.FREE, "en", null);
    }

    private static PlanResource at(String url) {
        return new PlanResource(ResourceKind.DOC, url, "Guide", ResourceCost.FREE, "en", null);
    }

    private static PrivateReason reason(String topic) {
        return reason(request(topic));
    }

    /** Null if it is shareable. */
    private static PrivateReason reason(PlanRequest request) {
        return reason(ShareableRequest.screen(request));
    }

    private static PrivateReason reason(PlanBlueprint plan) {
        return reason(ShareablePlan.screen(plan));
    }

    private static PrivateReason reason(Screened<?> screened) {
        return screened instanceof Private<?>(PrivateReason reason) ? reason : null;
    }
}
