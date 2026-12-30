package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.questengine.identity.OwnerCheck;
import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.config.QuestEngineProperties.Jobs;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Who writes to the response of a stream, and what becomes of the request if that fails. */
@Timeout(30)
class JobStreamsTest {

    private static final UUID JOB = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();

    private final JobStore store = mock(JobStore.class);
    private final CountDownLatch blocked = new CountDownLatch(1);
    private JobStreams streams;
    private MockMvc web;
    private volatile boolean sendersFail;

    /** One stream for each user, and a time limit that no test reaches. */
    @BeforeEach
    void start() {
        Duration any = Duration.ofMinutes(2);
        JobMessages messages = new JobMessages(mock(PolicyReview.class), new PreviewStates(new FakeSafety()));
        streams = new JobStreams(store, messages, new QuestEngineProperties(null, null, null, null, null, null,
                new Jobs(3, any, any, any, any, Duration.ofMillis(20), any, 1, any, 1, any, any, null, any), null, null,
                null, null, null, null));
        streams.start();
        OwnerCheck owner = mock(OwnerCheck.class);
        when(owner.require(any(), any())).thenAnswer(call -> call.<Optional<?>>getArgument(0).orElseThrow());
        Filter failing = (request, response, chain) -> chain.doFilter(request, failing((HttpServletResponse) response));
        web = MockMvcBuilders.standaloneSetup(new JobController(store, owner, streams, messages)).addFilters(failing).build();
    }

    @AfterEach
    void stop() {
        blocked.countDown();
        streams.stop();
    }

    @Test
    void theFirstStateIsSentByTheRequestItself() throws Exception {
        when(store.find(JOB)).thenReturn(Optional.of(job(JobStatus.QUEUED))).thenAnswer(call -> {
            blocked.await();
            return Optional.empty();
        });

        MvcResult result = open();

        assertThat(result.getRequest().isAsyncStarted()).isTrue();
        assertThat(result.getResponse().getContentAsString()).contains("event:job", "\"status\":\"QUEUED\"");
    }

    @Test
    void aFinishedJobNeedsNoSenderAtAll() throws Exception {
        when(store.find(JOB)).thenReturn(Optional.of(job(JobStatus.SUCCEEDED))).thenAnswer(call -> {
            blocked.await();
            return Optional.empty();
        });

        MvcResult result = open();
        result.getAsyncResult(5_000);

        assertThat(result.getResponse().getContentAsString()).containsOnlyOnce("event:job").contains("SUCCEEDED");
    }

    /** As Tomcat does when two threads write its headers at once. */
    @Test
    void aResponseThatBreaksEndsTheRequestAndFreesThePlace() throws Exception {
        when(store.find(JOB)).thenReturn(Optional.of(job(JobStatus.QUEUED)), Optional.of(job(JobStatus.RUNNING)));
        sendersFail = true;

        MvcResult broken = open();

        assertThat(broken.getAsyncResult(5_000)).isInstanceOf(IllegalStateException.class);
        sendersFail = false;
        MvcResult next = open();
        assertThat(next.getRequest().isAsyncStarted()).as("the only place is free").isTrue();
        assertThat(next.getResponse().getContentAsString()).contains("RUNNING");
    }

    private MvcResult open() throws Exception {
        return web.perform(get("/api/jobs/{id}/events", JOB)).andReturn();
    }

    private HttpServletResponse failing(HttpServletResponse response) {
        return new HttpServletResponseWrapper(response) {
            @Override
            public void flushBuffer() throws IOException {
                if (sendersFail && Thread.currentThread().getName().startsWith("job-stream-")) {
                    throw new NullPointerException("made up");
                }
                super.flushBuffer();
            }
        };
    }

    private static Job job(JobStatus status) {
        return new Job(JOB, USER, JobKind.GENERATE, "m", KeySource.OURS, status, 1, null, null, null, null, null, null,
                false, null, null, null, Instant.EPOCH, Instant.EPOCH, Instant.EPOCH);
    }
}
