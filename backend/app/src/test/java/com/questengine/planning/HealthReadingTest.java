package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Which requests are about health whatever a model says (task 2.5.2). What is only kept private is for the sharing tests. */
class HealthReadingTest {

    @ParameterizedTest
    @ValueSource(strings = {"manage my lupus", "Lose weight", "Live with ADHD", "a 1500 kcal day", "Stop self-harm",
            "l u p u s", "d-i-a-b-e-t-e-s", "di4betes", "d\u00ecabetes", "\uff4c\uff55\uff50\uff55\uff53",
            "lu\u200bpus", "get into better shape"})
    void aStrongWordIsHealth(String request) {
        assertThat(HealthReading.isCertain(request)).isTrue();
    }

    /** They keep a topic private, but would make a disclaimer of every other plan. */
    @ParameterizedTest
    @ValueSource(strings = {"Running Docker", "Stress testing an API", "Neural networks with recovery",
            "Meal planning app in React", "Handling exceptions in the heart of Java"})
    void aWeakWordOnlyKeepsATopicPrivate(String request) {
        assertThat(HealthReading.isCertain(request)).isFalse();
        assertThat(HealthReading.hasSign(request, true)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Learn Rust", "", "\u5b57", "File I/O in C++", "12 34"})
    void anythingElseIsNoSign(String request) {
        assertThat(HealthReading.isCertain(request)).isFalse();
        assertThat(HealthReading.hasSign(request, true)).isFalse();
    }
}
