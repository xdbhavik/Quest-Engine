package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** What a stored preview is when it is looked at (tasks 2.6.2 and 2.6.4). */
class PreviewStatesTest {

    private final FakeSafety safety = new FakeSafety();
    private final PreviewStates states = new PreviewStates(safety);

    @Test
    void itIsOpenOnlyUnderTheSafetyVersionThatAllowedIt() {
        assertThat(states.of(job(PreviewState.OPEN, false, "safety-test"))).isEqualTo(PreviewState.OPEN);
        assertThat(states.of(job(PreviewState.OPEN, false, "safety-older"))).isEqualTo(PreviewState.OUTDATED);
        assertThat(states.of(job(PreviewState.OPEN, false, null))).isEqualTo(PreviewState.OUTDATED);
    }

    @Test
    void withoutAPolicyItIsOutdatedUntilThePolicyComesBack() {
        Job job = job(PreviewState.OPEN, false, "safety-test");
        safety.inForce = false;
        assertThat(states.of(job)).isEqualTo(PreviewState.OUTDATED);

        safety.inForce = true;
        assertThat(states.of(job)).isEqualTo(PreviewState.OPEN);
    }

    @Test
    void itExpiresWhetherOrNotTheCleanUpHasRun() {
        assertThat(states.of(job(PreviewState.OPEN, true, "safety-test"))).isEqualTo(PreviewState.EXPIRED);
        assertThat(states.of(job(PreviewState.OPEN, true, "safety-older"))).isEqualTo(PreviewState.EXPIRED);
    }

    @ParameterizedTest
    @EnumSource(value = PreviewState.class, names = {"ACCEPTED", "REJECTED", "EXPIRED"})
    void aDecisionStaysWhateverHappensLater(PreviewState decided) {
        safety.inForce = false;

        assertThat(states.of(job(decided, true, "safety-older"))).isEqualTo(decided);
    }

    @Test
    void aJobThatMadeNoneHasNoState() {
        assertThat(states.of(job(null, false, null))).isNull();
        assertThat(states.unavailable(job(null, false, null)).error().details()).containsEntry("state", "NONE");
    }

    private static Job job(PreviewState state, boolean overdue, String version) {
        Preview preview = state == null ? null
                : new Preview(PlanOrigin.GENERATED, state, Instant.EPOCH, overdue, UUID.randomUUID());
        return new Job(UUID.randomUUID(), UUID.randomUUID(), JobKind.GENERATE, "m", KeySource.OURS,
                JobStatus.SUCCEEDED, 1, null, null, null, null, null, version, false, null, preview, null,
                Instant.EPOCH, Instant.EPOCH, Instant.EPOCH);
    }
}
