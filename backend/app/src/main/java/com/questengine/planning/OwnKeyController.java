package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.identity.CurrentUser;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Policy;
import com.questengine.shared.error.ApiException;
import com.questengine.shared.web.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user's own provider keys. */
@RestController
@RequestMapping("/api/me/ai-keys")
class OwnKeyController {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final OwnKeys keys;
    private final CurrentUser currentUser;
    private final RateLimiter limiter;
    private final Policy limits;

    OwnKeyController(OwnKeys keys, CurrentUser currentUser, RateLimiter limiter, QuestEngineProperties properties) {
        this.keys = keys;
        this.currentUser = currentUser;
        this.limiter = limiter;
        this.limits = properties.rateLimits().aiKey();
    }

    @GetMapping
    List<OwnKeyResponse> list() {
        return keys.list(currentUser.id()).stream().map(OwnKeyResponse::of).toList();
    }

    /**
     * Takes {@code {"key": "..."}}. The body is read here, because the errors of the usual way repeat a value that they
     * cannot read, which a log could then hold.
     */
    @PutMapping(path = "/{provider}", consumes = MediaType.APPLICATION_JSON_VALUE)
    OwnKeyResponse save(@PathVariable String provider, @RequestBody byte[] body, HttpServletRequest request) {
        AiProvider known = known(provider);
        keys.requireAvailable(known);
        // Every request counts: each can make the provider check a key, and nobody may try out keys through us.
        limiter.checkUserFirst("ai-key", limits, request.getRemoteAddr(), currentUser.id().toString());
        return OwnKeyResponse.of(keys.save(currentUser.id(), known, key(body)));
    }

    @DeleteMapping("/{provider}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable String provider) {
        keys.remove(currentUser.id(), known(provider));
    }

    private static AiProvider known(String provider) {
        return AiProvider.find(provider)
                .orElseThrow(() -> ApiException.notFound("There is no such provider."));
    }

    private static ProviderKey key(byte[] body) {
        JsonNode json;
        try {
            json = JSON.readTree(body);
        } catch (IOException ex) {
            json = null;
        }
        if (json == null || !json.isObject() || json.size() != 1 || !json.path("key").isTextual()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MALFORMED_JSON",
                    "The request body is missing or is not valid JSON for this endpoint.", Map.of());
        }
        try {
            return ProviderKey.of(json.get("key").textValue().strip());
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Some fields are not valid.",
                    Map.of("fields", List.of(Map.of("field", "key", "message",
                            "must hold 1 to 500 letters, digits and signs without spaces"))));
        }
    }
}
