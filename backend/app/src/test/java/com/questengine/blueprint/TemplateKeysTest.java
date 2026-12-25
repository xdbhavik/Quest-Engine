package com.questengine.blueprint;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Progress is tied to these keys, so a change here would cut every learner off from their work. */
class TemplateKeysTest {

    @Test
    void keysAreTheSameEverywhereAndForever() {
        assertThat(TemplateKeys.node("made-up", "first"))
                .isEqualTo(UUID.fromString("9ed9a428-a992-3a33-b334-8ad00050d013"));
        assertThat(TemplateKeys.node("made-up", "last"))
                .isEqualTo(UUID.fromString("c134032a-c7c8-3e68-82ca-ccac41bee5b9"));
        assertThat(TemplateKeys.item("made-up", "first", "read"))
                .isEqualTo(UUID.fromString("10b5785b-3fe9-3455-a4bf-db2aefc204e2"));
    }

    @Test
    void theSameNameElsewhereIsAnotherKey() {
        assertThat(TemplateKeys.node("a", "x")).isNotEqualTo(TemplateKeys.node("b", "x"));
        assertThat(TemplateKeys.item("a", "x", "i")).isNotEqualTo(TemplateKeys.item("a", "y", "i"));
    }
}
