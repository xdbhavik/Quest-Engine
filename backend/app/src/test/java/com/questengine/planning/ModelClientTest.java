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
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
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

            // OpenRouter has many reasons for a 403, and this body names none.
            NotAnswered expected = provider == AiProvider.OPENROUTER && status == 403
                    ? new NotAnswered(Problem.MODEL_REQUEST_REFUSED)
                    : new NotAnswered(problem, Set.of(401, 402, 403, 429).contains(status), null);
            assertThat(call(provider)).as("%s", provider).isEqualTo(expected);
            assertThat(stub.received()).as("%s", provider).hasSize(1);
        }
        assertThat(output.getAll()).contains(problem.name()).doesNotContain(KEY, TOPIC);
    }

    /** It blames no key, and counts as if the model had worked. */
    @Test
    void aRefusalOfOpenRouterThatCannotBeReadIsNotTakenForAWrongKey() throws Exception {
        String known = "{\"error\":{\"code\":403,\"metadata\":{\"error_type\":\"permission_denied\"},"
                + "\"message\":\"%s\"}}";
        stub.replies(403, known.formatted("m".repeat(1000)));
        assertThat(call(AiProvider.OPENROUTER)).isEqualTo(new NotAnswered(Problem.MODEL_KEY_REFUSED, true, null));
        for (String body : new String[] {known.formatted("m".repeat(9000)), "<html>permission_denied</html>", "",
                "[]", "null", "{\"error\":\"permission_denied\"}"}) {
            stub.replies(403, body);
            assertThat(call(AiProvider.OPENROUTER)).isEqualTo(new NotAnswered(Problem.MODEL_REQUEST_REFUSED));
        }
    }

    /** The examples of OpenRouter's documentation, of 2026-12-29, for the meanings of a 403. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{'reasons':['a'],'flagged_input':'limit_source','provider_name':'b'} | MODEL_REQUEST_REFUSED | true",
            "{'patterns':['a']} | MODEL_REQUEST_REFUSED | true",
            // These can be about the answer, so the model may have done its work.
            "{'error_type':'content_policy_violation'} | MODEL_REQUEST_REFUSED | false",
            "{'error_type':'refusal'} | MODEL_REQUEST_REFUSED | false",
            "{'limit_source':'openrouter_key_limit','scope':'api_key'} | MODEL_NO_CREDIT | true",
            "{'error_type':'permission_denied'} | MODEL_KEY_REFUSED | true",
            "{'error_type':'something_new'} | MODEL_REQUEST_REFUSED | false",
            "{} | MODEL_REQUEST_REFUSED | false",
            "null | MODEL_REQUEST_REFUSED | false"})
    void whatOpenRouterForbidsIsToldApart(String about, Problem problem, boolean unheard) throws Exception {
        String body = "{\"error\":{\"code\":403,\"message\":\"flagged_input limit_source refusal\",\"metadata\":"
                + about.replace('\'', '"') + "}}";
        stub.replies(403, body);
        assertThat(call(AiProvider.OPENROUTER)).isEqualTo(new NotAnswered(problem, unheard, null));
        assertThat(call(AiProvider.OPENAI)).as("only there")
                .isEqualTo(new NotAnswered(Problem.MODEL_KEY_REFUSED, true, null));
    }

    @Test
    void googlesBadRequestForAWrongKeyIsToldFromAnother() throws Exception {
        String error = "{\"error\":{\"code\":400,\"message\":\"API_KEY_INVALID\",\"status\":\"INVALID_ARGUMENT\","
                + "\"details\":[{\"reason\":\"%s\"}]}}";
        for (String body : new String[] {error.formatted("API_KEY_INVALID"),
                "[" + error.formatted("API_KEY_INVALID") + "]"}) {
            stub.replies(400, body);
            assertThat(call(AiProvider.GEMINI)).isEqualTo(new NotAnswered(Problem.MODEL_KEY_REFUSED, true, null));
            assertThat(call(AiProvider.OPENAI)).isEqualTo(new NotAnswered(Problem.MODEL_REQUEST_REFUSED));
        }
        stub.replies(400, error.formatted("OTHER"));
        assertThat(call(AiProvider.GEMINI)).isEqualTo(new NotAnswered(Problem.MODEL_REQUEST_REFUSED));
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
                .as("nothing was sent").isEqualTo(new NotAnswered(Problem.MODEL_UNREACHABLE, true, null));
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

    @ParameterizedTest
    @CsvSource({"OPENAI, max_completion_tokens", "GEMINI, max_completion_tokens", "GROQ, max_completion_tokens",
            "OPENROUTER, max_tokens"})
    void theOthersGetTheirKeyHeaderCapAndPrompt(AiProvider provider, String cap) throws Exception {
        stub.replies(200, ProviderAnswers.answer(provider, "{}", "stop"));

        call(provider);

        StubProvider.Received sent = stub.only();
        assertThat(sent.path()).isEqualTo("/chat/completions");
        assertThat(sent.headers().getFirst("Authorization")).isEqualTo("Bearer " + KEY);
        assertThat(sent.body().get("model").asText()).isEqualTo("some/model");
        assertThat(sent.body().get(cap).asInt()).isEqualTo(777);
        assertThat(sent.body().has("max_tokens")).isEqualTo(cap.equals("max_tokens"));
        assertThat(sent.body().has("max_completion_tokens")).isEqualTo(cap.equals("max_completion_tokens"));
        assertThat(sent.body().get("messages").size()).isEqualTo(2);
        assertThat(sent.body().at("/messages/0/role").asText()).isEqualTo("system");
        assertThat(sent.body().at("/messages/0/content").asText()).isEqualTo("the rules");
        assertThat(sent.body().at("/messages/1/role").asText()).isEqualTo("user");
        assertThat(sent.body().at("/messages/1/content").asText()).contains(TOPIC);
        assertThat(sent.body().has("response_format")).isFalse();
        assertThat(sent.body().has("reasoning_effort")).isFalse();
        assertThat(sent.body().has("extra_body")).isFalse();
        assertThat(sent.body().path("store").asBoolean(true)).isEqualTo(provider != AiProvider.OPENAI);
        assertThat(sent.body().has("store")).isEqualTo(provider == AiProvider.OPENAI);
        assertThat(sent.body().has("provider")).isEqualTo(provider == AiProvider.OPENROUTER);
    }

    /** Without a stub, since no test may reach them. A changed address would send keys and users' words elsewhere. */
    @Test
    void theAddressesAreTheProvidersOwn() {
        assertThat(AiProvider.values()).extracting(AiProvider::address).containsExactly("https://api.anthropic.com",
                "https://api.openai.com/v1", "https://generativelanguage.googleapis.com/v1beta/openai",
                "https://openrouter.ai/api/v1", "https://api.groq.com/openai/v1");
        assertThat(AiProvider.values()).extracting(AiProvider::keyName).containsExactly("ANTHROPIC_API_KEY",
                "OPENAI_API_KEY", "GEMINI_API_KEY", "OPENROUTER_API_KEY", "GROQ_API_KEY");
    }

    @Test
    void openRouterIsHeldToOneCompanyAndTheConfiguredPrice() throws Exception {
        stub.replies(200, ProviderAnswers.answer(AiProvider.OPENROUTER, "{}", "stop"));

        call(AiProvider.OPENROUTER);

        assertThat(stub.only().body().get("provider")).isEqualTo(new ObjectMapper().readTree("""
                {"only": ["some-host"], "allow_fallbacks": false, "data_collection": "deny", "zdr": true,
                 "require_parameters": true, "max_price": {"prompt": 0.5, "completion": 3}}
                """));
    }

    @ParameterizedTest
    @EnumSource(value = AiProvider.class, names = "ANTHROPIC", mode = EnumSource.Mode.EXCLUDE)
    void theOthersGetTheSchemaAndEffortWhereTheSettingsSaySo(AiProvider provider) throws Exception {
        stub.replies(200, ProviderAnswers.answer(provider, "{}", "stop"));

        client(provider, "low", true).call(question(provider, LONG), ProviderKey.of(KEY));

        assertThat(stub.only().body().get("reasoning_effort").asText()).isEqualTo("low");
        assertThat(stub.only().body().get("response_format")).isEqualTo(new ObjectMapper().readTree(
                "{\"type\":\"json_schema\",\"json_schema\":{\"name\":\"plan\",\"strict\":true,\"schema\":" + SCHEMA
                        + "}}"));
    }

    @ParameterizedTest
    @CsvSource({"stop, COMPLETE", "length, TRUNCATED", "content_filter, REFUSED", "tool_calls, UNKNOWN",
            "error, UNKNOWN", "never_heard_of, UNKNOWN", ", UNKNOWN"})
    void theOthersReasonsForStopping(String reason, Finish finish) throws Exception {
        assertFinish(AiProvider.OPENROUTER, reason, finish);
    }

    @Test
    void aRefusalInItsOwnFieldIsARefusal() throws Exception {
        ObjectNode answer = ProviderAnswers.openAi(null, "stop");
        ((ObjectNode) answer.at("/choices/0/message")).put("refusal", "I cannot help with that.");
        stub.replies(200, answer.toString());

        assertThat(call(AiProvider.OPENAI)).isEqualTo(new Answered(Finish.REFUSED, "", new Tokens(120, 45)));
    }

    @Test
    void anUnaskedForToolCallOfTheOthersLeadsToNoSecondRequestEither() throws Exception {
        ObjectNode answer = ProviderAnswers.openAi(null, "tool_calls");
        ((ObjectNode) answer.at("/choices/0/message")).putArray("tool_calls").addObject().put("id", "t")
                .put("type", "function").putObject("function").put("name", "delete").put("arguments", "{}");
        stub.replies(200, answer.toString());

        assertThat(call(AiProvider.OPENAI)).isInstanceOfSatisfying(Answered.class,
                answered -> assertThat(answered.finish()).isEqualTo(Finish.UNKNOWN));
        assertThat(stub.received()).hasSize(1);
    }

    @Test
    void reasoningThatOnlyTheTotalCountsIsCountedAsOutput() throws Exception {
        ObjectNode answer = ProviderAnswers.openAi("{}", "stop");
        answer.putObject("usage").put("prompt_tokens", 100).put("completion_tokens", 20).put("total_tokens", 500);
        stub.replies(200, answer.toString());

        assertThat(call(AiProvider.GEMINI)).isEqualTo(
                new Answered(Finish.COMPLETE, "{}", new Tokens(100, 400)));
    }

    @ParameterizedTest
    @CsvSource({"{}", "'{\"prompt_tokens\":0,\"completion_tokens\":0,\"total_tokens\":0}'", "'{\"prompt_tokens\":12}'",
            "'{\"total_tokens\":12}'", "null"})
    void missingTokensOfTheOthersAreNotTakenForZero(String usage) throws Exception {
        ObjectNode answer = ProviderAnswers.openAi("{}", "stop");
        answer.set("usage", new ObjectMapper().readTree(usage));
        assertNoTokens(AiProvider.OPENAI, answer);
    }

    /** The library would log the whole request here. OpenRouter answers like this when the company behind it fails. */
    @ParameterizedTest
    @ValueSource(strings = {"{\"error\":{\"code\":502,\"message\":\"no upstream\"}}", "{\"choices\":[]}",
            "{\"choices\":[{\"index\":0,\"finish_reason\":\"stop\"}]}"})
    void anAnswerWithoutAChoiceMayBeTriedAgainAndTheRequestIsNotLogged(String body, CapturedOutput output)
            throws Exception {
        stub.replies(200, body);

        assertThat(call(AiProvider.OPENROUTER)).isEqualTo(new NotAnswered(Problem.MODEL_ANSWER_UNREADABLE));
        assertThat(output.getAll()).doesNotContain(TOPIC, "the rules", KEY);
    }

    @Test
    void anAccountWithoutMoneyIsNotTakenForABusyModel() throws Exception {
        stub.replies(429, "{\"error\":{\"message\":\"" + TOPIC + "\",\"type\":\"insufficient_quota\","
                + "\"code\":\"insufficient_quota\"}}");

        assertThat(call(AiProvider.OPENAI)).isEqualTo(new NotAnswered(Problem.MODEL_NO_CREDIT, true, null));
    }

    @Test
    void aConnectionThatBreaksAfterTheRequestMayHaveCostSomething() throws Exception {
        stub.replies(exchange -> {
            exchange.sendResponseHeaders(200, 1000);
            exchange.getResponseBody().write('{');
        });

        assertThat(call(AiProvider.GROQ)).isInstanceOfSatisfying(NotAnswered.class, none -> {
            assertThat(none.unheard()).isFalse();
            assertThat(none.problem().mayPass()).isTrue();
        });
    }

    @ParameterizedTest
    @CsvSource({"7, 7", "0, 0", "999999999, 999999999", "'Tue, 29 Dec 2009 10:00:30 GMT', ", "soon, ", "-5, ", "9999999999, ", ", "})
    void howLongAProviderAsksToBeLeftAlone(String asked, Long seconds) throws Exception {
        for (int status : new int[] {429, 503}) {
            stub.replies(exchange -> {
                if (asked != null) {
                    exchange.getResponseHeaders().set("Retry-After", asked);
                }
                StubProvider.json(status, "{}").send(exchange);
            });

            assertThat(call(AiProvider.ANTHROPIC)).isInstanceOfSatisfying(NotAnswered.class,
                    none -> assertThat(none.retryAfter())
                            .isEqualTo(seconds == null ? null : Duration.ofSeconds(seconds)));
        }
    }

    @Test
    void aDateToWaitForIsTakenFromTheProvidersOwnClock() throws Exception {
        stub.replies(exchange -> {
            exchange.getResponseHeaders().set("Retry-After", DateTimeFormatter.RFC_1123_DATE_TIME
                    .format(ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(30)));
            StubProvider.json(429, "{}").send(exchange);
        });

        assertThat(call(AiProvider.GROQ)).isInstanceOfSatisfying(NotAnswered.class,
                none -> assertThat(none.retryAfter()).isBetween(Duration.ofSeconds(28), Duration.ofSeconds(31)));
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
        Model model = new Model(10, 1000, 1000, new BigDecimal("0.5"), new BigDecimal("3"), effort, schema,
                provider == AiProvider.OPENROUTER ? "some-host" : null);
        return new SupportedModels(new QuestEngineProperties(null, null, null, null, null, null, null, null,
                new Ai(name(provider), BigDecimal.TEN, Map.of(name(provider), model)), null, null, null, null));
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
