package com.questengine.planning;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Jobs;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

/** The two steps of a sweep do not depend on each other. */
class JobSweeperTest {

    @Test
    void lostJobsAreTakenBackEvenIfLateOnesCannotBeTimedOut() {
        JobStore store = mock(JobStore.class);
        when(store.timeOut()).thenThrow(new DataAccessResourceFailureException("not now"));
        when(store.recover(3)).thenReturn(List.of());
        Duration any = Duration.ofSeconds(1);

        new JobSweeper(store, new QuestEngineProperties(null, null, null, null, null, null,
                new Jobs(3, any, any, any, any, any, any, 1, any, 1, any, any, null, any), null, null, null, null, null, null))
                .sweep();

        verify(store).recover(3);
    }
}
