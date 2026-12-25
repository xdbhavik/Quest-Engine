package com.questengine.gamification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The time of the last run that finished, which tells a stopped job from a clean one (task 1.9.5). */
class XpReconciliationTest {

    private static final Instant NOW = Instant.parse("2026-01-02T03:30:00Z");

    private final JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final XpReconciliation reconciliation =
            new XpReconciliation(jdbc, meters, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void aRunThatFinishesRecordsItsTime() {
        when(jdbc.sql(anyString()).query(ArgumentMatchers.<RowMapper<Object>>any()).list()).thenReturn(List.of());
        assertThat(lastSuccess()).isZero();

        reconciliation.run();

        assertThat(lastSuccess()).isEqualTo(NOW.getEpochSecond());
    }

    @Test
    void aRunThatFailsRecordsNothing() {
        when(jdbc.sql(anyString()))
                .thenThrow(new DataAccessResourceFailureException("down"));

        assertThatThrownBy(reconciliation::run).isInstanceOf(DataAccessResourceFailureException.class);

        assertThat(lastSuccess()).isZero();
    }

    private double lastSuccess() {
        return meters.get("quest_engine.xp.reconciliation.last.success.timestamp").gauge().value();
    }
}
