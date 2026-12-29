package com.questengine.planning;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The models that a plan can be asked for with. */
@RestController
class AiModelsController {

    /**
     * Models by name, which begins with the provider.
     *
     * @param ours with our key: the one in use, or none
     * @param own  with a key of the user's own, whether or not they have saved one. Empty while that is switched off
     */
    record AiModelsResponse(List<String> ours, List<String> own) {
    }

    private final ModelChoices choices;

    AiModelsController(ModelChoices choices) {
        this.choices = choices;
    }

    @GetMapping("/api/ai-models")
    AiModelsResponse get() {
        return new AiModelsResponse(choices.ours().stream().toList(), choices.own());
    }
}
