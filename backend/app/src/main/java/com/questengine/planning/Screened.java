package com.questengine.planning;

import java.util.Optional;

/** What screening decided. A private request or plan is still served to its own user, just never shared. */
public sealed interface Screened<T> {

    record Shareable<T>(T value) implements Screened<T> {
    }

    record Private<T>(PrivateReason reason) implements Screened<T> {
    }

    default Optional<T> shareable() {
        return this instanceof Shareable<T>(T value) ? Optional.of(value) : Optional.empty();
    }
}
