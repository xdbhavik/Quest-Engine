package com.questengine.blueprint;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class NodeXpTest {

    @ParameterizedTest
    @CsvSource({
            "1, 5",
            "25, 5",
            "27, 5",
            "28, 6",
            "32, 6",
            "33, 7",
            "497, 99",
            "498, 100",
            "500, 100",
            "10000, 100",
    })
    void aFifthOfTheMinutesRoundedAndKeptBetween5And100(int minutes, int xp) {
        assertThat(NodeXp.of(minutes)).isEqualTo(xp);
    }
}
