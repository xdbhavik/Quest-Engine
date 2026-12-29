package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.planning.ProviderKeyCheck.Result;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Asking a provider whether it accepts a user's key (task 2.4b.2), against a stub on this computer. */
@ExtendWith(OutputCaptureExtension.class)
class ProviderKeyCheckTest {

    private static final String KEY = "marker-key-77f0";

    private final StubProvider stub = new StubProvider();
    private final ProviderKeyCheck check = new ProviderKeyCheck(any -> stub.address(), Duration.ofSeconds(10));

    @AfterEach
    void close() {
        stub.close();
    }

    /** Without a stub, as no test may reach the providers. The addresses are checked in ModelClientTest. */
    @Test
    void eachProviderIsAskedWhatUsesNoTokens() {
        assertThat(AiProvider.values()).extracting(AiProvider::checkPath)
                .containsExactly("/v1/models", "/models", "/models", "/key", "/models");
    }

    @ParameterizedTest
    @EnumSource(AiProvider.class)
    void oneRequestCarriesTheKeyInTheProvidersHeader(AiProvider provider) {
        assertThat(check(provider)).isEqualTo(Result.ACCEPTED);

        StubProvider.Received sent = stub.only();
        assertThat(sent.method()).isEqualTo("GET");
        assertThat(sent.path()).isEqualTo(provider.checkPath());
        boolean anthropic = provider == AiProvider.ANTHROPIC;
        assertThat(sent.headers().getFirst("x-api-key")).isEqualTo(anthropic ? KEY : null);
        assertThat(sent.headers().getFirst("anthropic-version")).isEqualTo(anthropic ? "2023-06-01" : null);
        assertThat(sent.headers().getFirst("Authorization")).isEqualTo(anthropic ? null : "Bearer " + KEY);
    }

    @ParameterizedTest
    @CsvSource({"400, REFUSED", "401, REFUSED", "402, REFUSED", "403, REFUSED", "404, UNKNOWN", "408, UNKNOWN",
            "429, UNKNOWN", "500, UNKNOWN", "503, UNKNOWN", "204, UNKNOWN"})
    void onlyAPlainYesIsAYesAndNothingTheProviderSaysIsLogged(int status, Result result, CapturedOutput output) {
        stub.replies(exchange -> {
            byte[] body = ("{\"error\":\"No such key: " + KEY + "\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, status == 204 ? -1 : body.length);
            if (status != 204) {
                exchange.getResponseBody().write(body);
            }
        });

        assertThat(check(AiProvider.OPENAI)).isEqualTo(result);
        assertThat(stub.received()).hasSize(1);
        assertThat(output.getAll()).contains(Integer.toString(status)).doesNotContain(KEY);
    }

    @Test
    void aRedirectIsNotFollowedSoTheKeyGoesNowhereElse() {
        try (StubProvider elsewhere = new StubProvider()) {
            stub.replies(exchange -> {
                exchange.getResponseHeaders().add("Location", elsewhere.address() + "/models");
                exchange.sendResponseHeaders(302, -1);
            });

            for (AiProvider provider : AiProvider.values()) {
                assertThat(check(provider)).isEqualTo(Result.UNKNOWN);
            }
            assertThat(elsewhere.received()).isEmpty();
        }
    }

    @Test
    void aProviderThatDoesNotAnswerOrCannotBeReachedIsNoAnswer(CapturedOutput output) {
        CountDownLatch end = new CountDownLatch(1);
        stub.replies(exchange -> {
            try {
                end.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        long start = System.nanoTime();

        assertThat(new ProviderKeyCheck(any -> stub.address(), Duration.ofMillis(500))
                .check(AiProvider.GROQ, ProviderKey.of(KEY))).isEqualTo(Result.UNKNOWN);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(4));
        end.countDown();
        assertThat(new ProviderKeyCheck(any -> "http://127.0.0.1:1", Duration.ofSeconds(10))
                .check(AiProvider.GROQ, ProviderKey.of(KEY))).isEqualTo(Result.UNKNOWN);
        assertThat(output.getAll()).doesNotContain(KEY);
    }

    @Test
    void anInterruptIsKeptForTheCaller() {
        Thread.currentThread().interrupt();

        assertThat(check(AiProvider.GROQ)).isEqualTo(Result.UNKNOWN);
        assertThat(Thread.interrupted()).isTrue();
    }

    private Result check(AiProvider provider) {
        return check.check(provider, ProviderKey.of(KEY));
    }
}
