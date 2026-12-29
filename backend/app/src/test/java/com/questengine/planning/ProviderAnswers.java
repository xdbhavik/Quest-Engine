package com.questengine.planning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Answers in the form each provider gives them, written by hand from their documentation. None is a recording. */
final class ProviderAnswers {

    private static final ObjectMapper JSON = new ObjectMapper();

    private ProviderAnswers() {
    }

    /** @param finish the provider's own word, null for none */
    static String answer(AiProvider provider, String text, String finish) {
        return (provider == AiProvider.ANTHROPIC ? anthropic(text, finish) : openAi(text, finish)).toString();
    }

    /** The word with which a provider says that its answer is whole. */
    static String complete(AiProvider provider) {
        return provider == AiProvider.ANTHROPIC ? "end_turn" : "stop";
    }

    static ObjectNode anthropic(String text, String finish) {
        ObjectNode answer = JSON.createObjectNode().put("id", "msg_1").put("type", "message").put("role", "assistant")
                .put("model", "some-model").put("stop_reason", finish).put("newer_than_the_library", true);
        answer.putArray("content").addObject().put("type", "text").put("text", text);
        answer.putObject("usage").put("input_tokens", 120).put("output_tokens", 45);
        return answer;
    }

    static ObjectNode openAi(String text, String finish) {
        ObjectNode answer = JSON.createObjectNode().put("id", "chatcmpl-1").put("object", "chat.completion")
                .put("created", 1).put("model", "some-model").put("newer_than_the_library", true);
        ObjectNode choice = answer.putArray("choices").addObject().put("index", 0).put("finish_reason", finish);
        choice.putObject("message").put("role", "assistant").put("content", text);
        answer.putObject("usage").put("prompt_tokens", 120).put("completion_tokens", 45).put("total_tokens", 165);
        return answer;
    }
}
