package com.questengine.planning;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.questengine.planning.ModelAnswer.NotAnswered;
import com.questengine.planning.ModelAnswer.Problem;
import com.questengine.planning.SupportedModels.SupportedModel;
import java.net.http.HttpClient;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Calls a provider through Spring AI. Each call has a connector of its own as well as what {@link OneCall} gives it. What
 * is shared between calls holds no key.
 */
@Component
class SpringAiModelClient implements ModelClient {

    private static final Logger log = LoggerFactory.getLogger(SpringAiModelClient.class);

    /** A field or a reason for stopping that is newer than the library must not cost the whole answer. */
    private static final ObjectMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL)
            .build();

    private final SupportedModels models;
    private final Function<AiProvider, String> addresses;

    @Autowired
    SpringAiModelClient(SupportedModels models) {
        this(models, AiProvider::address);
    }

    /** For tests, which must not reach a provider. */
    SpringAiModelClient(SupportedModels models, Function<AiProvider, String> addresses) {
        this.models = models;
        this.addresses = addresses;
    }

    @Override
    public ModelAnswer call(ModelCall call, ProviderKey key) throws InterruptedException {
        SupportedModel model = models.find(call.model())
                .orElseThrow(() -> new IllegalStateException("Model " + call.model() + " is not in the settings"));
        try {
            return OneCall.within(call.limit(), http -> connector(model.provider())
                    .ask(model, call, key, addresses.apply(model.provider()), restClient(http)));
        } catch (TimeoutException ex) {
            log.warn("Model {} did not answer in {} ms", call.model(), call.limit().toMillis());
            return new NotAnswered(Problem.MODEL_TIMEOUT);
        } catch (ExecutionException ex) {
            NotAnswered none = ProviderErrors.of(ex.getCause());
            // No message and no cause: they can repeat the request or what the provider made of it.
            log.warn("The call to model {} failed: {}, {}", call.model(), none.problem(),
                    ex.getCause().getClass().getName());
            return none;
        }
    }

    private static ModelConnector connector(AiProvider provider) {
        return switch (provider) {
            case ANTHROPIC -> new AnthropicConnector();
            case OPENAI, GEMINI, OPENROUTER, GROQ -> new OpenAiConnector();
        };
    }

    private static RestClient.Builder restClient(HttpClient http) {
        return RestClient.builder()
                .requestFactory(new JdkClientHttpRequestFactory(http))
                .messageConverters(converters -> {
                    converters.clear();
                    converters.add(new MappingJackson2HttpMessageConverter(JSON));
                });
    }
}
