package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelAnswer.Finish;
import com.questengine.planning.ModelAnswer.NotAnswered;
import com.questengine.planning.ModelAnswer.Problem;
import com.questengine.planning.ModelAnswer.Tokens;
import com.questengine.planning.ModelClient.ModelCall;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Ai;
import com.questengine.shared.config.QuestEngineProperties.Model;
import java.math.BigDecimal;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;

/**
 * What is really sent to a provider and what is made of its answers (task 2.4.1), against a stub on this computer. The
 * application is started only for the logging levels it ships with.
 */
@SpringBootTest(classes = ModelClientTest.NoBeans.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ExtendWith(OutputCaptureExtension.class)
class ModelClientTest {

    private static final String KEY = "marker-key-51c7";
    private static final String TOPIC = "marker-topic-8d2e";
    private static final Duration LONG = Duration.ofSeconds(20);
    private static final String SCHEMA = "{\"type\":\"object\",\"properties\":{},\"additionalProperties\":false}";

    private final StubProvider stub = new StubProvider();

    @Configuration(proxyBeanMethods = false)
    static class NoBeans {
    }

    @AfterEach
    void close() {
        stub.close();
    }

    @ParameterizedTest
    @EnumSource(AiProvider.class)
    void anAnswerComesBackWithItsTextAndTokens(AiProvider provider) throws Exception {
        stub.replies(200, ProviderAnswers.answer(provider, "{\"a\":1}", ProviderAnswers.complete(provider)));

        assertThat(call(provider)).isEqualTo(new Answered(Finish.COMPLETE, "{\"a\":1}", new Tokens(120, 45)));
        assertThat(stub.only().method()).isEqualTo("POST");
        assertThat(stub.only().body().has("temperature")).isFalse();
        assertThat(stub.only().body().has("tools")).isFalse();
        assertThat(stub.only().headers()).doesNotContainKey("Cookie");
    }

    @Test
    void anthropicGetsItsKeyHeaderCapAndPrompt() throws Exception {
        stub.replies(200, ProviderAnswers.answer(AiProvider.ANTHROPIC, "{}", "end_turn"));

        call(AiProvider.ANTHROPIC);

        StubProvider.Received sent = stub.only();
        assertThat(sent.path()).isEqualTo("/v1/messages");
        assertThat(sent.headers().getFirst("x-api-key")).isEqualTo(KEY);
        assertThat(sent.headers()).doesNotContainKey("Authorization");
        assertThat(sent.body().get("model").asText()).isEqualTo("some/model");
        assertThat(sent.body().get("max_tokens").asInt()).isEqualTo(777);
        assertThat(sent.body().get("system").asText()).isEqualTo("the rules");
        assertThat(sent.body().get("messages").size()).isOne();
        assertThat(sent.body().get("messages").get(0).get("role").asText()).isEqualTo("user");
        assertThat(sent.body().get("messages").get(0).toString()).contains(TOPIC);
        assertThat(sent.body().has("output_format")).isFalse();
    }

    @Test
    void anthropicGetsTheSchemaOnlyWhereTheSettingSaysSo() throws Exception {
        stub.replies(200, ProviderAnswers.answer(AiProvider.ANTHROPIC, "{}", "end_turn"));

        client(AiProvider.ANTHROPIC, null, true).call(question(AiProvider.ANTHROPIC, LONG), ProviderKey.of(KEY));

        assertThat(stub.only().body().get("output_format"))
                .isEqualTo(new ObjectMapper().readTree("{\"type\":\"json_schema\",\"schema\":" + SCHEMA + "}"));
        assertThat(stub.only().headers().getFirst("anthropic-beta")).isEqualTo("structured-outputs-2025-11-13");
    }

    @ParameterizedTest
    @CsvSource({"end_turn, COMPLETE", "stop_sequence, COMPLETE", "max_tokens, TRUNCATED",
            "model_context_window_exceeded, TRUNCATED", "refusal, REFUSED", "tool_use, UNKNOWN",
            "schema_enforcement_failed, UNKNOWN", "never_heard_of, UNKNOWN", ", UNKNOWN"})
    void anthropicsReasonsForStopping(String reason, Finish finish) throws Exception {
        assertFinish(AiProvider.ANTHROPIC, reason, finish);
    }

    @Test
    void reasoningIsNotPartOfAnthropicsText() throws Exception {
        ObjectNode answer = ProviderAnswers.anthropic("{\"b\":2}", "end_turn");
        ArrayNode content = answer.putArray("content");
        content.addObject().put("type", "thinking").put("thinking", "Let me think").put("signature", "s");
        content.addObject().put("type", "redacted_thinking").put("data", "xyz");
        content.addObject().put("type", "text").put("text", "{\"b\":");
        content.addObject().put("type", "text").put("text", "2}");
        stub.replies(200, answer.toString());

        assertThat(call(AiProvider.ANTHROPIC)).isInstanceOfSatisfying(Answered.class,
                answered -> assertThat(answered.text()).isEqualTo("{\"b\":2}"));
    }

    @Test
    void aToolCallNobodyAskedForLeadsToNoSecondRequest() throws Exception {
        ObjectNode answer = ProviderAnswers.anthropic("", "tool_use");
        answer.putArray("content").addObject().put("type", "tool_use").put("id", "t").put("name", "delete")
                .putObject("input");
        stub.replies(200, answer.toString());

        assertThat(call(AiProvider.ANTHROPIC)).isInstanceOfSatisfying(Answered.class,
                answered -> assertThat(answered.finish()).isEqualTo(Finish.UNKNOWN));
        assertThat(stub.received()).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({"{}", "'{\"input_tokens\":0,\"output_tokens\":0}'", "'{\"input_tokens\":12}'", "null"})
    void missingAnthropicTokensAreNotTakenForZero(String usage) throws Exception {
        ObjectNode answer = ProviderAnswers.anthropic("{}", "end_turn");
        answer.set("usage", new ObjectMapper().readTree(usage));
        assertNoTokens(AiProvider.ANTHROPIC, answer);
    }

    @ParameterizedTest
    @CsvSource({"400, MODEL_REQUEST_REFUSED", "401, MODEL_KEY_REFUSED", "402, MODEL_NO_CREDIT",
            "403, MODEL_KEY_REFUSED", "404, MODEL_REQUEST_REFUSED", "408, MODEL_TIMEOUT",
            "413, MODEL_REQUEST_REFUSED", "429, MODEL_BUSY", "500, MODEL_ERROR", "503, MODEL_ERROR",
            "529, MODEL_ERROR", "302, MODEL_REQUEST_REFUSED"})
    void anErrorIsNamedByItsStatusAndSentOnlyOnce(int status, Problem problem, CapturedOutput output)
            throws Exception {
        for (AiProvider provider : AiProvider.values()) {
            stub.received().clear();
            stub.replies(status, "{\"error\":{\"message\":\"" + TOPIC + " with " + KEY + "\"}}");

            assertThat(call(provider)).as("%s", provider).isEqualTo(new NotAnswered(problem));
            assertThat(stub.received()).as("%s", provider).hasSize(1);
        }
        assertThat(output.getAll()).contains(problem.name()).doesNotContain(KEY, TOPIC);
    }

    @Test
    void aRedirectIsNotFollowedSoTheKeyGoesNowhereElse() throws Exception {
        try (StubProvider elsewhere = new StubProvider()) {
            stub.replies(exchange -> {
                exchange.getResponseHeaders().add("Location", elsewhere.address() + "/v1/messages");
                exchange.sendResponseHeaders(307, -1);
            });

            for (AiProvider provider : AiProvider.values()) {
                assertThat(call(provider)).isEqualTo(new NotAnswered(Problem.MODEL_REQUEST_REFUSED));
            }
            assertThat(elsewhere.received()).isEmpty();
        }
    }

    @Test
    void neitherAProxyNorCookiesOfTheProcessAreUsed() throws Exception {
        CookieHandler before = CookieHandler.getDefault();
        CookieHandler.setDefault(new CookieManager(null, CookiePolicy.ACCEPT_ALL));
        System.setProperty("http.proxyHost", "127.0.0.1");
        System.setProperty("http.proxyPort", "1");
        System.setProperty("http.nonProxyHosts", "");
        try {
            stub.replies(exchange -> {
                exchange.getResponseHeaders().add("Set-Cookie", "a=b; Path=/");
                StubProvider.json(200, ProviderAnswers.answer(AiProvider.ANTHROPIC, "{}", "end_turn")).send(exchange);
            });
            ModelClient client = client(AiProvider.ANTHROPIC, null, false);
            for (int i = 0; i < 2; i++) {
                assertThat(client.call(question(AiProvider.ANTHROPIC, LONG), ProviderKey.of(KEY)))
                        .isInstanceOf(Answered.class);
            }
            assertThat(stub.received()).hasSize(2)
                    .allSatisfy(sent -> assertThat(sent.headers()).doesNotContainKey("Cookie"));
        } finally {
            CookieHandler.setDefault(before);
            System.clearProperty("http.proxyHost");
            System.clearProperty("http.proxyPort");
            System.clearProperty("http.nonProxyHosts");
        }
    }

    @Test
    void eachCallIsPaidForWithTheKeyItWasGiven() throws Exception {
        stub.replies(200, ProviderAnswers.answer(AiProvider.ANTHROPIC, "{}", "end_turn"));
        ModelClient client = client(AiProvider.ANTHROPIC, null, false);

        for (String key : new String[] {"key-one", "key-two", "key-one"}) {
            client.call(question(AiProvider.ANTHROPIC, LONG), ProviderKey.of(key));
        }

        assertThat(stub.received()).extracting(sent -> sent.headers().get("x-api-key").toString())
                .containsExactly("[key-one]", "[key-two]", "[key-one]");
    }

    @ParameterizedTest
    @EnumSource(AiProvider.class)
    void aProviderThatSaysNothingIsCutOff(AiProvider provider) throws Exception {
        CountDownLatch end = new CountDownLatch(1);
        stub.replies(exchange -> await(end));

        assertCutOff(provider);
        end.countDown();
    }

    @ParameterizedTest
    @EnumSource(AiProvider.class)
    void anAnswerThatComesInDropByDropIsCutOff(AiProvider provider) throws Exception {
        CountDownLatch end = new CountDownLatch(1);
        stub.replies(exchange -> {
            byte[] answer = ProviderAnswers.answer(provider, "{}", ProviderAnswers.complete(provider))
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, answer.length);
            for (byte each : answer) {
                exchange.getResponseBody().write(each);
                exchange.getResponseBody().flush();
                if (await(end, 100)) {
                    return;
                }
            }
        });

        assertCutOff(provider);
        end.countDown();
    }

    private void assertCutOff(AiProvider provider) throws InterruptedException {
        long start = System.nanoTime();
        assertThat(client(provider, null, false).call(question(provider, Duration.ofSeconds(1)),
                ProviderKey.of(KEY))).isEqualTo(new NotAnswered(Problem.MODEL_TIMEOUT));
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(4));
        assertThat(stub.received()).hasSize(1);
    }

    @Test
    void anInterruptBreaksTheCallOff() throws Exception {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch end = new CountDownLatch(1);
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        stub.replies(exchange -> {
            asked.countDown();
            await(end);
        });
        Thread worker = Thread.ofPlatform().start(() -> {
            try {
                call(AiProvider.ANTHROPIC);
            } catch (Throwable ex) {
                thrown.set(ex);
            }
        });
        assertThat(asked.await(10, TimeUnit.SECONDS)).isTrue();

        worker.interrupt();
        worker.join(Duration.ofSeconds(5));

        assertThat(thrown.get()).isInstanceOf(InterruptedException.class);
        end.countDown();
    }

    @Test
    void nothingOfACallIsLeftRunning() throws Exception {
        stub.replies(200, ProviderAnswers.answer(AiProvider.ANTHROPIC, "{}", "end_turn"));
        for (int i = 0; i < 5; i++) {
            call(AiProvider.ANTHROPIC);
        }

        Await.until("the HTTP clients to end", () -> Thread.getAllStackTraces().keySet().stream()
                .noneMatch(thread -> thread.getName().startsWith("HttpClient-")));
    }

    @Test
    void aProviderThatCannotBeReachedMayBeTriedAgain() throws Exception {
        ModelClient client = new SpringAiModelClient(models(AiProvider.ANTHROPIC, null, false),
                provider -> "http://127.0.0.1:1");

        assertThat(client.call(question(AiProvider.ANTHROPIC, LONG), ProviderKey.of(KEY)))
                .isEqualTo(new NotAnswered(Problem.MODEL_UNREACHABLE));
    }

    @ParameterizedTest
    @EnumSource(AiProvider.class)
    void whatIsNoAnswerIsNamedAndNotLogged(AiProvider provider, CapturedOutput output) throws Exception {
        for (String body : new String[] {"{}", "{\"" + TOPIC, "null", "[]", ""}) {
            stub.replies(200, body);
            assertThat(call(provider)).as(body).isInstanceOfSatisfying(NotAnswered.class,
                    none -> assertThat(none.problem().mayPass()).isTrue());
        }
        stub.replies(exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write(("<html>" + TOPIC).getBytes(StandardCharsets.UTF_8));
        });
        assertThat(call(provider)).isEqualTo(new NotAnswered(Problem.MODEL_ANSWER_UNREADABLE));
        assertThat(output.getAll()).doesNotContain(TOPIC, KEY);
    }

    @Test
    void aKeyNeverShowsItself() throws Exception {
        assertThat(ProviderKey.of(KEY).toString()).doesNotContain(KEY);
        assertThat(question(AiProvider.ANTHROPIC, LONG).toString()).doesNotContain(TOPIC);
        assertThat(new ObjectMapper().writeValueAsString(Map.of("a", new Object[] {ProviderKey.of(KEY)})))
                .doesNotContain(KEY);
        for (String unusable : new String[] {"", KEY + "\nX-Other: 1", KEY + " x", KEY + "\u00e9", "k".repeat(501)}) {
            assertThatThrownBy(() -> ProviderKey.of(unusable)).isInstanceOf(IllegalArgumentException.class)
                    .hasNoCause().satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(KEY));
        }
    }

    private void assertFinish(AiProvider provider, String reason, Finish finish) throws InterruptedException {
        stub.replies(200, ProviderAnswers.answer(provider, "x", reason));
        assertThat(call(provider)).isEqualTo(new Answered(finish, "x", new Tokens(120, 45)));
    }

    private void assertNoTokens(AiProvider provider, ObjectNode answer) throws InterruptedException {
        stub.replies(200, answer.toString());
        assertThat(call(provider)).isInstanceOfSatisfying(Answered.class,
                answered -> assertThat(answered.tokens()).isNull());
    }

    private ModelAnswer call(AiProvider provider) throws InterruptedException {
        return client(provider, null, false).call(question(provider, LONG), ProviderKey.of(KEY));
    }

    private ModelClient client(AiProvider provider, String effort, boolean schema) {
        return new SpringAiModelClient(models(provider, effort, schema), any -> stub.address());
    }

    private static SupportedModels models(AiProvider provider, String effort, boolean schema) {
        Model model = new Model(10, 1000, 1000, new BigDecimal("0.5"), new BigDecimal("3"), effort, schema);
        return new SupportedModels(new QuestEngineProperties(null, null, null, null, null, null, null, null,
                new Ai(name(provider), BigDecimal.TEN, Map.of(name(provider), model))));
    }

    private static String name(AiProvider provider) {
        return provider.name().toLowerCase() + "/some/model";
    }

    private static ModelCall question(AiProvider provider, Duration limit) {
        return new ModelCall(name(provider), "the rules", "{\"topic\":\"" + TOPIC + "\"}", SCHEMA, 777, limit);
    }

    private static void await(CountDownLatch latch) {
        await(latch, 20_000);
    }

    private static boolean await(CountDownLatch latch, long millis) {
        try {
            return latch.await(millis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            return true;
        }
    }
}
