package com.questengine.planning;

import com.questengine.planning.ModelAnswer.Finish;
import com.questengine.planning.ModelClient.ModelCall;
import com.questengine.planning.SupportedModels.SupportedModel;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.anthropic.api.AnthropicApi;
import org.springframework.ai.anthropic.api.AnthropicApi.ChatCompletionRequest.OutputFormat;
import org.springframework.web.client.RestClient;

/** Anthropic's own API. */
final class AnthropicConnector implements ModelConnector {

    /** The one beta the library's schema field needs. By default it would ask for others too. */
    private static final String BETA = "structured-outputs-2025-11-13";

    @Override
    public ModelAnswer ask(SupportedModel model, ModelCall call, ProviderKey key, String address,
            RestClient.Builder http) {
        AnthropicApi api = AnthropicApi.builder()
                .baseUrl(address)
                .apiKey(key)
                .anthropicBetaFeatures(BETA)
                .restClientBuilder(http)
                .webClientBuilder(ModelConnector.noStreaming())
                .responseErrorHandler(new ProviderErrors(model.provider()))
                .build();
        // No temperature: some models refuse any, and the library's default is only used if no options are given.
        AnthropicChatOptions options = AnthropicChatOptions.builder()
                .model(model.id())
                .maxTokens(call.maxOutputTokens())
                // Otherwise a tool call that nobody asked for would be answered with a second request.
                .internalToolExecutionEnabled(false)
                .build();
        if (model.settings().jsonSchema()) {
            options.setOutputFormat(new OutputFormat(call.schema()));
        }
        AnthropicChatModel chat = AnthropicChatModel.builder()
                .anthropicApi(api)
                .defaultOptions(options)
                .retryTemplate(ModelConnector.onlyOnce())
                .build();
        return ModelConnector.read(chat.call(ModelConnector.prompt(call)), AnthropicConnector::finish);
    }

    private static Finish finish(String reason) {
        return switch (reason) {
            case "end_turn", "stop_sequence" -> Finish.COMPLETE;
            case "max_tokens", "model_context_window_exceeded" -> Finish.TRUNCATED;
            case "refusal" -> Finish.REFUSED;
            default -> Finish.UNKNOWN;
        };
    }
}
