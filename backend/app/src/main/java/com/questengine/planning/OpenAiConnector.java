package com.questengine.planning;

import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelAnswer.Finish;
import com.questengine.planning.ModelClient.ModelCall;
import com.questengine.planning.SupportedModels.SupportedModel;
import java.util.List;
import java.util.Map;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.openai.api.ResponseFormat;
import org.springframework.web.client.RestClient;

/** OpenAI's chat completions, which Gemini, OpenRouter and Groq offer too, each with differences of its own. */
final class OpenAiConnector implements ModelConnector {

    @Override
    public ModelAnswer ask(SupportedModel model, ModelCall call, ProviderKey key, String address,
            RestClient.Builder http) {
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(address)
                .completionsPath("/chat/completions")
                .apiKey(key)
                .restClientBuilder(http)
                .webClientBuilder(ModelConnector.noStreaming())
                .responseErrorHandler(new ProviderErrors(model.provider()))
                .build();
        OpenAiChatModel chat = OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(options(model, call))
                .retryTemplate(ModelConnector.onlyOnce())
                .build();
        ChatResponse response = chat.call(ModelConnector.prompt(call));
        ModelAnswer answer = ModelConnector.read(response, OpenAiConnector::finish);
        // A refusal is a field of its own, and the reason for stopping does not mention it.
        return answer instanceof Answered answered && refused(response)
                ? new Answered(Finish.REFUSED, answered.text(), answered.tokens()) : answer;
    }

    /** No temperature: some models refuse any, and the library's default is only used if no options are given. */
    private static OpenAiChatOptions options(SupportedModel model, ModelCall call) {
        OpenAiChatOptions.Builder options = OpenAiChatOptions.builder()
                .model(model.id())
                // Otherwise a tool call that nobody asked for would be answered with a second request.
                .internalToolExecutionEnabled(false);
        if (model.provider() == AiProvider.OPENROUTER) {
            options.maxTokens(call.maxOutputTokens()).extraBody(route(model));
        } else {
            // It counts reasoning too, which max_tokens may not.
            options.maxCompletionTokens(call.maxOutputTokens());
        }
        if (model.provider() == AiProvider.OPENAI) {
            // Otherwise the account's own setting decides whether the user's words are kept. Others refuse the field.
            options.store(false);
        }
        if (model.settings().reasoningEffort() != null) {
            options.reasoningEffort(model.settings().reasoningEffort());
        }
        if (model.settings().jsonSchema()) {
            options.responseFormat(ResponseFormat.builder()
                    .type(ResponseFormat.Type.JSON_SCHEMA)
                    .jsonSchema(ResponseFormat.JsonSchema.builder().name("plan").schema(call.schema()).strict(true)
                            .build())
                    .build());
        }
        return options.build();
    }

    /**
     * OpenRouter passes a request on to one of many companies. This names the one, which must not keep or learn from the
     * request, must know every field in it and must not cost more than the settings say. Otherwise all of that could
     * change from call to call.
     */
    private static Map<String, Object> route(SupportedModel model) {
        return Map.of("provider", Map.of(
                "only", List.of(model.settings().upstream()),
                "allow_fallbacks", false,
                "data_collection", "deny",
                "zdr", true,
                "require_parameters", true,
                "max_price", Map.of(
                        "prompt", model.settings().inputPrice(),
                        "completion", model.settings().outputPrice())));
    }

    private static boolean refused(ChatResponse response) {
        return response.getResults().stream()
                .anyMatch(part -> part.getOutput().getMetadata().get("refusal") instanceof String text
                        && !text.isEmpty());
    }

    /** The library's names for the reasons. One it does not know has become an empty name. */
    private static Finish finish(String reason) {
        return switch (reason) {
            case "STOP" -> Finish.COMPLETE;
            case "LENGTH" -> Finish.TRUNCATED;
            case "CONTENT_FILTER" -> Finish.REFUSED;
            default -> Finish.UNKNOWN;
        };
    }
}
