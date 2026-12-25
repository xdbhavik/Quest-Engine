package com.questengine.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class LevelTest {

    @ParameterizedTest
    @CsvSource({"0,1", "99,1", "100,2", "399,2", "400,3", "899,3", "900,4", "999999999999,100000",
            "1000000000000,100001"})
    void aLevelStartsAtTheSquareTimesOneHundred(long totalXp, int level) {
        assertThat(Level.of(totalXp)).isEqualTo(level);
    }

    @ParameterizedTest
    @ValueSource(longs = {-100, Long.MIN_VALUE})
    void aNegativeTotalIsRefused(long totalXp) {
        assertThatThrownBy(() -> Level.of(totalXp)).isInstanceOf(ArithmeticException.class);
    }
}
