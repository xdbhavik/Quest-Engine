package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Jobs;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The wait before another attempt (task 2.4.4). */
class RetryDelaysTest {

    @ParameterizedTest
    @CsvSource({"1, , 5", "2, , 20", "3, , 20", "1, 3, 5", "1, 12, 12", "2, 12, 20", "1, 60, 60", "1, 3600, 60"})
    void itGrowsAndIsLongerIfTheProviderAsksUpToALimit(int attempt, Long asked, long seconds) {
        Duration any = Duration.ofMinutes(3);
        RetryDelays delays = new RetryDelays(new QuestEngineProperties(null, null, null, null, null, null,
                new Jobs(3, any, any, any, any, any, any, 1, any, 1, any, any,
                        List.of(Duration.ofSeconds(5), Duration.ofSeconds(20)), Duration.ofSeconds(60)),
                null, null, null, null, null, null));

        assertThat(delays.after(attempt, asked == null ? null : Duration.ofSeconds(asked)))
                .isEqualTo(Duration.ofSeconds(seconds));
    }
}
