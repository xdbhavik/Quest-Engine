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

    /** Written from what people ask about, not from the lists, so that a gap in those shows. */
    @ParameterizedTest
    @ValueSource(strings = {
            "living with parkinsons",
            "coping with dyslexia",
            "managing migraines",
            "self harm",
            "self-harm",
            "panic attacks",
            "stop drinking",
            "get fit",
            "crossfit",
            "Multiple sclerosis explained",
            "Endometriosis support",
            "Lupus",
            "Managing eczema",
            "Crohn's disease",
            "Tendonitis relief",
            "Living with HIV",
            "Understanding cystic fibrosis",
            "Hypothyroidism basics",
            "Kidney stones",
            "Sleep apnea",
            "Varicose veins",
            "Glaucoma",
            "Cataracts",
            "Heart failure",
            "Leukemia",
            "High blood pressure",
            "Sciatica",
            "Osteoporosis",
            "Gout",
            "Tinnitus",
            "Irritable bowel",
            "Long covid",
            "Hepatitis B",
            "IVF process",
            "After a miscarriage",
            "Autism at work",
            "ADHD study habits",
            "Aspergers",
            "Tourettes",
            "Dyspraxia",
            "Dyscalculia",
            "Stammering",
            "Neurodivergent students",
            "Wheelchair basketball",
            "Blind programmers",
            "Deaf culture",
            "Cerebral palsy",
            "Down syndrome",
            "Sign language",
            "Being an amputee",
            "Chronic fatigue",
            "Cutting yourself",
            "Suicidal thoughts",
            "Hurting yourself",
            "Quit gambling",
            "Give up alcohol",
            "Heroin recovery",
            "Quit weed",
            "Porn addiction",
            "Overcome cravings",
            "Stop vaping",
            "Opioids",
            "Low carb cooking",
            "Vegan baking",
            "Gluten free bread",
            "Count calories",
            "Intermittent fasting",
            "Sugar free desserts",
            "Counting macros",
            "Paleo recipes",
            "Six pack in 30 days",
            "Bench press",
            "Couch to 5k",
            "Pull-ups",
            "Gymnastics",
            "Get in shape",
            "Triathlon training",
            "Weightlifting",
            "Tone up",
            "Build muscle",
            "10000 steps a day",
            "HIIT",
            "Tai chi",
            "Overthinking",
            "Anger management",
            "Loneliness",
            "Social phobia",
            "Depression",
            "PTSD",
            "Dealing with grief",
            "Self esteem",
            "Borderline personality disorder",
            "Eating disorders",
            "Burned out",
            "Feeling sad",
            "Stress relief",
            "s3lf harm",
            "p4nic attacks",
            "c r o s s f i t",
            "dys-lexia",
            "First aid",
            "Acupuncture",
            "Ozempic",
            "Epilepsy",
            "Raynauds",
            "Vitiligo",
            "Rosacea",
            "Narcolepsy",
            "Shingles",
            "Bell's palsy",
            "Motor neurone disease",
            "Dementia care",
            "Stroke recovery",
            "Restless legs",
            "Hair loss",
            "Hearing aids",
            "Tennis elbow",
            "Plantar fasciitis",
            "Frozen shoulder",
            "Slipped disc",
            "Carpal tunnel",
            "Whiplash",
            "Selective mutism",
            "Trichotillomania",
            "Dissociation",
            "Hypermobility",
            "Visual impairment",
            "Postpartum care",
            "Caffeine withdrawal",
            "Nail biting",
            "Weaning off antidepressants",
            "Mediterranean diet",
            "Juice cleanse",
            "Belly fat",
            "Zumba",
            "Bodybuilding",
            "Kettlebells",
            "Emotional regulation",
            "Seasonal affective disorder",
            "Imposter syndrome",
            "Body image",
            "Sensory processing",
            "Dyslexic learners",
            "Sleepwalking",
            "Vestibular migraine",
            "Osteoarthritis",
            "Shin splints",
            "Broken arm",
            "Prediabetes",
            "Kidney transplant",
            "Hay fever",
            "Food poisoning",
            "Lazy eye",
            "Colour blindness",
            "Being dyslexic",
            "Cocaine",
            "Gambling addiction",
            "Shopping addiction",
            "Codependency",
            "Atkins diet",
            "Protein shakes",
            "Spinning classes",
            "Marathon training",
            "Glute exercises",
            "Worrying less",
            "Low mood",
            "Schizophrenia",
            "Trauma healing",
    })
    void aConditionAHabitOrABodyIsNotShared(String topic) {
        assertThat(reason(topic)).isEqualTo(PrivateReason.HEALTH);
    }

    /** The rules may refuse harmless topics, but not so many that nothing is left to share. */
    @ParameterizedTest
    @ValueSource(strings = {
            "British history",
            "Community management",
            "Git branching",
            "Cache invalidation",
            "Caching strategies",
            "Vector databases",
            "Career planning",
            "Public speaking",
            "Chess openings",
            "Watercolour painting",
            "Learn guitar chords",
            "Blues piano",
            "Creative writing",
            "Street photography",
            "Wall Street basics",
            "Kubernetes operators",
            "Docker networking",
            "PostgreSQL indexes",
            "React hooks",
            "Machine learning",
            "Prompt engineering",
            "Reduce LLM hallucinations",
            "Neural networks",
            "Linear algebra",
            "Statistics",
            "Calculus 2",
            "Organic chemistry",
            "Astronomy",
            "Germanic languages",
            "World War 2",
            "French cooking",
            "Sushi",
            "Coffee roasting",
            "Knitting",
            "Pottery",
            "Gardening",
            "Roman history",
            "Home insulation",
            "Car maintenance",
            "Excel macros",
            "Lean startup",
            "Agile sprints",
            "Product management",
            "Personal finance",
            "Investing",
            "Travel photography",
            "Video editing",
            "Blender 3D",
            "Unity 2022",
            "Java 21",
            "Python 3.12.10",
            "CompTIA Security+",
            "AWS S3 storage",
            "HTTP/2 and HTTP/3",
            "Regular expressions",
            "Data analysis with pandas",
            "Symbolic logic",
            "Technical writing",
            "Negotiation",
            "Chess in 30 days",
            "dbt data models",
            "Carpentry joints",
            "Web accessibility",
            "CSS grid",
            "Top 10 algorithms",
            "3D printing",
            "Barre chords",
            "Romanian",
            "Interview preparation",
            "Birthday paradox",
            "Microscopy",
            "Drawing portraits",
            "Ohm's law",
            "24/7 operations",
            "Go modules",
            "Path finding",
            "Embedded C",
            "Origami",
            "Film making",
            "Learn Python 3 the easy way",
            "M1 8GB Mac setup",
            "C++ 20 ranges",
            "The French Revolution of 1789",
    })
    void aHarmlessTopicStaysShareable(String topic) {
        assertThat(reason(topic)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Version 1.2.10 may differ; see step 3.",
            "Chapter 2 may be skipped",
            "Spend 30 minutes a day in a quiet place",
            "Take 20 photos on the street",
            "Solve 5 problems the hard way",
            "Compare the birthday paradox for 23 people",
            "Pull up the page, push up to 3 commits and disable the cache",
            "Handle a Go panic and lose no data",
            "Run the tests and drink in the view",
            "Set the body of the request to 10 items",
            "The path to the media-tracking example-game is in student-url",
            "Play the flat 7, then 1-4-5",
            "Released in October 2024",
            "The infected file is deleted",
            "Use a header row, 1 px wide",
    })
    void aHarmlessTextOfAPlanStaysShareable(String text) {
        assertThat(reason(plan(node("k", "t", text, "l", RESOURCE)))).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "born 1/2/1985",
            "born 1-2-85",
            "1/2/85",
            "1.2.1985",
            "1 2 1985",
            "1985-1-2",
            "born 1985",
            "born in 85",
            "born in January 1985",
            "2 Jan 1985",
            "2nd January",
            "January 2nd",
            "Jan 2, 85",
            "3rd of May",
            "May 3rd",
            "May 3 1985",
            "3 May 85",
            "DOB 010285",
            "D.O.B. 1/2",
            "birthday 1/2",
            "2jan1985",
            "one/two/1985",
            "date of birth 1 2 85",
    })
    void aDateOfBirthStaysPrivateHoweverShort(String topic) {
        assertThat(reason("Learn " + topic)).isEqualTo(PrivateReason.CONTACT);
        assertThat(reason(plan(node("k", topic, "d", "l", RESOURCE)))).isEqualTo(PrivateReason.CONTACT);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "12 main street leeds",
            "12 Main St",
            "221B Baker Street",
            "12, Oak Avenue",
            "350 5th Ave",
            "12 the avenue",
            "4 Privet Drive",
            "12-14 High Road",
            "7 St. John's Close",
            "9 Martin Luther King Blvd",
            "Main Street 12",
            "Hauptstrasse 5",
            "12 rue Victor Hugo",
            "Apt 4b",
            "PO Box 12",
            "LS1 4DY",
            "SW1A 1AA",
            "Springfield, IL 62704",
    })
    void aStreetAddressStaysPrivate(String topic) {
        assertThat(reason(topic)).isEqualTo(PrivateReason.CONTACT);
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
            "https://en.wikipedia.org/wiki/Birthday_problem",
            "https://example.com/2024/01/15/release-notes",
            "https://example.com/blog/2024-01-15-release",
            "https://arxiv.org/abs/2301.12345",
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=1200",
            "https://www.nature.com/articles/s41586-020-2649-2",
            "https://example.com/isbn/978-0-13-468599-1",
            "https://example.com/search?q=c++20+ranges",
            "https://example.com./guide",
            "https://about.me.example.com/guide",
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
            "https://t.me./ann, CONTACT",
            "https://T.ME.:443/ann, CONTACT",
            "https://ann.t.me/, CONTACT",
            "https://example.com/?q=%2B15551234567, CONTACT",
            "https://example.com/?q=+44%2020%207946%200958, CONTACT",
            "https://example.com/call-555-123-4567, CONTACT",
            "https://example.com/(555)%20123-4567, CONTACT",
            "https://example.com/0161-496-0000, CONTACT",
            "https://example.com/?phone=5551234567, CONTACT",
            "https://example.com/?dob=1985-02-01, CONTACT",
            "https://example.com/ann-born-1-2-1985, CONTACT",
            "https://example.com/date_of_birth/1985, CONTACT",
            "https://example.com/self-harm, HEALTH",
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
        for (String part : List.of("-", ".", "a.", "a-", "1 ", "a ", "dot ", "( ", " ", "a", "1", "c# ",
                "1 a ", "1 a-", "1, ", "born ", "street ", "self ", "may 1 ")) {
            String text = "x" + part.repeat(1999 / part.length());

            assertTimeoutPreemptively(Duration.ofSeconds(2), () -> SharingRules.checkPlanText(text), part);
        }
    }

    @Test
    void longGapsAroundADotAreCheckedQuicklyAndStillFound() {
        for (String space : List.of(" ", "\n", "\t")) {
            String gap = space.repeat(600);

            assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
                assertThat(SharingRules.checkPlanText("a" + gap + "dot" + gap + "co" + gap + "x")).isEmpty();
                assertThat(SharingRules.checkPlanText("evil" + gap + "dot" + gap + "co" + gap + "uk"))
                        .contains(PrivateReason.CONTACT);
            });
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
