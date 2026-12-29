package com.questengine.planning;

import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelAnswer.Finish;
import com.questengine.planning.ModelAnswer.NotAnswered;
import com.questengine.planning.ModelAnswer.Problem;
import com.questengine.planning.ModelAnswer.Tokens;
import com.questengine.planning.ModelClient.ModelCall;
import com.questengine.planning.SupportedModels.SupportedModel;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

/**
 * Speaks one provider's language, through Spring AI 1.1.8. Every call builds the library's objects anew, because they
 * hold the key: one that was shared could pay for somebody else's call.
 */
interface ModelConnector {

    /** What the library marks a block of reasoning with. */
    List<String> REASONING_MARKS = List.of("signature", "data");

    /**
     * @param address where the provider is, without a slash at the end
     * @param http    for this call only
     */
    ModelAnswer ask(SupportedModel model, ModelCall call, ProviderKey key, String address, RestClient.Builder http);

    /** The library would try ten times. */
    static RetryTemplate onlyOnce() {
        return RetryTemplate.builder().maxAttempts(1).build();
    }

    /**
     * For streaming, which is not used, though the library insists on having it. Its default would start an HTTP client
     * for each call that nothing closes.
     */
    static WebClient.Builder noStreaming() {
        return WebClient.builder().clientConnector((method, uri, request) ->
                Mono.error(new UnsupportedOperationException("Answers are not streamed")));
    }

    static Prompt prompt(ModelCall call) {
        return new Prompt(List.of(new SystemMessage(call.system()), new UserMessage(call.user())));
    }

    /** @param finish what each of the provider's reasons for stopping means */
    static ModelAnswer read(ChatResponse response, Function<String, Finish> finish) {
        List<Generation> parts = response.getResults();
        if (parts.isEmpty()) {
            return new NotAnswered(Problem.MODEL_ANSWER_UNREADABLE);
        }
        String text = parts.stream()
                .map(Generation::getOutput)
                .filter(part -> part.getText() != null && !isReasoning(part.getMetadata()))
                .map(part -> part.getText())
                .collect(Collectors.joining());
        String reason = parts.getFirst().getMetadata().getFinishReason();
        return new Answered(reason == null ? Finish.UNKNOWN : finish.apply(reason), text,
                tokens(response.getMetadata().getUsage()));
    }

    private static boolean isReasoning(Map<String, Object> marks) {
        return REASONING_MARKS.stream().anyMatch(marks::containsKey);
    }

    /**
     * The library makes zeros of counts that are missing, and no answer costs nothing, so a zero means that they are not
     * known. Some providers leave reasoning out of the output and only in the total.
     */
    private static Tokens tokens(Usage usage) {
        if (usage == null || usage.getPromptTokens() <= 0 || usage.getCompletionTokens() <= 0) {
            return null;
        }
        return new Tokens(usage.getPromptTokens(),
                Math.max(usage.getCompletionTokens(), usage.getTotalTokens() - usage.getPromptTokens()));
    }
}
