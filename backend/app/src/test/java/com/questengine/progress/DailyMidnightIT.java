package com.questengine.progress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** The budget starts again at the learner's midnight, not the server's. */
class DailyMidnightIT extends ProgressApiTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    @MockitoBean
    private Clock clock;

    @Test
    void spentMinutesResetAtTheLearnersMidnight() throws Exception {
        LocalDate day = LocalDate.now(ZONE);
        Instant midnight = day.plusDays(1).atStartOfDay(ZONE).toInstant();
        at(midnight.minus(1, ChronoUnit.MINUTES));
        ApiClient ann = signIn("ann");
        assertThat(ann.patch("/api/me", Map.of("timezone", ZONE.getId())).statusCode()).isEqualTo(200);
        Quest quest = quest(ann, List.of(new Step("a", 60, false), new Step("b", 30, true)), "a>b");
        quest.done("start", "a");
        quest.done("complete", "a");

        JsonNode before = DailyIT.daily(ann);
        assertThat(before.get("date").asText()).isEqualTo(day.toString());
        assertThat(before.get("emptyReason").asText()).isEqualTo("BUDGET_SPENT");

        at(midnight);

        JsonNode after = DailyIT.daily(ann);
        assertThat(after.get("date").asText()).isEqualTo(day.plusDays(1).toString());
        assertThat(after.get("spentMinutes").asInt()).isZero();
        assertThat(DailyIT.sessions(after)).containsExactly("b 30");
    }

    private void at(Instant now) {
        when(clock.instant()).thenReturn(now);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        // Not when(...), which would call the earlier stub with a null zone.
        doAnswer(call -> Clock.fixed(now, call.getArgument(0))).when(clock).withZone(any());
    }
}
