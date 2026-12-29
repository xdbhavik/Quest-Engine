package com.questengine.planning;

import java.time.Duration;

/** Asks a model one question. This is the only way to a model provider. */
interface ModelClient {

    /**
     * What to ask.
     *
     * @param model           the name from the settings
     * @param system          our own rules, which hold nothing a user wrote
     * @param user            the data the rules are about
     * @param schema          the JSON schema of the answer
     * @param maxOutputTokens the most the model may write, any reasoning included
     * @param limit           the longest to wait for the whole answer
     */
    record ModelCall(String model, String system, String user, String schema, int maxOutputTokens, Duration limit) {

        /** It holds a user's words. */
        @Override
        public String toString() {
            return "ModelCall[model=" + model + "]";
        }
    }

    /**
     * Sends one request and never a second: whether to try again is for the caller. Whatever goes wrong at the provider
     * or on the way is an answer too, not an exception.
     *
     * @param key pays for this call only, and is not kept
     * @throws InterruptedException if the job was taken away meanwhile. The request is then broken off
     */
    ModelAnswer call(ModelCall call, ProviderKey key) throws InterruptedException;
}
