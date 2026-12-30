package com.questengine.planning;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.error.ApiException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Sends a job's state to its owner as server-sent events: first where it is, then each change, with a heartbeat in
 * between. A stream ends when the job does or at the time limit, after which the browser connects again. It reads the
 * database, so it sees a job that any instance works on. The limit on streams is for each user on one instance.
 */
@Component
class JobStreams implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(JobStreams.class);
    // Several, so that a slow reader does not hold up everyone else's stream.
    private static final int SENDERS = 4;

    /** What a change in is worth an event. A renewed lease is not. */
    private record Seen(JobStatus status, int attempts, UUID result, String errorCode) {
    }

    private final JobStore store;
    private final JobMessages messages;
    private final QuestEngineProperties.Jobs settings;
    private final Map<UUID, Integer> openByUser = new ConcurrentHashMap<>();
    private final Set<Stream> open = ConcurrentHashMap.newKeySet();
    private ScheduledThreadPoolExecutor senders;
    private volatile boolean running;

    JobStreams(JobStore store, JobMessages messages, QuestEngineProperties properties) {
        this.store = store;
        this.messages = messages;
        this.settings = properties.jobs();
    }

    /**
     * @param job a job the caller has already been shown to own
     * @throws ApiException a 429 if the user has as many streams as are allowed
     */
    synchronized SseEmitter open(Job job) {
        if (!running) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
                    "The service is temporarily unavailable.", Map.of());
        }
        AtomicBoolean taken = new AtomicBoolean();
        openByUser.compute(job.userId(), (user, count) -> {
            int now = count == null ? 0 : count;
            if (now >= settings.streamsPerUser()) {
                return count;
            }
            taken.set(true);
            return now + 1;
        });
        if (!taken.get()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS",
                    "Too many open job streams. Close one and try again.", Map.of());
        }
        Stream stream = new Stream(job);
        open.add(stream);
        // The first state goes out with the response's headers, on the request's own thread. A sender that did it could
        // write to the response while the request is still leaving the filters, which write to it as well.
        stream.show(job);
        long poll = settings.poll().toNanos();
        stream.follow(senders.scheduleWithFixedDelay(stream::tick, poll, poll, TimeUnit.NANOSECONDS));
        return stream.emitter;
    }

    @Override
    public synchronized void start() {
        senders = new ScheduledThreadPoolExecutor(SENDERS, Thread.ofPlatform().name("job-stream-", 1).factory());
        senders.setRemoveOnCancelPolicy(true);
        running = true;
    }

    /** Ends every stream first, or the web server's graceful shutdown would wait for them. */
    @Override
    public synchronized void stop() {
        running = false;
        open.forEach(Stream::complete);
        if (senders != null) {
            senders.shutdown();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private final class Stream {

        private final SseEmitter emitter;
        private final UUID jobId;
        private final UUID userId;
        private final long end = System.nanoTime() + settings.streamLimit().toNanos();
        private final AtomicBoolean closed = new AtomicBoolean();
        private volatile ScheduledFuture<?> task;
        private Seen last;
        private long lastSent;

        Stream(Job job) {
            this.jobId = job.id();
            this.userId = job.userId();
            // The stream ends itself at the limit. The container's timeout is only there in case it could not.
            this.emitter = new SseEmitter(settings.streamLimit().plusSeconds(5).toMillis());
            emitter.onCompletion(this::release);
            emitter.onError(failure -> release());
            emitter.onTimeout(this::complete);
        }

        void follow(ScheduledFuture<?> scheduled) {
            task = scheduled;
            if (closed.get()) {
                scheduled.cancel(false);
            }
        }

        void tick() {
            step(() -> store.find(jobId).ifPresentOrElse(this::advance, this::complete));
        }

        /** Sends the job as the caller has just read it. */
        void show(Job job) {
            step(() -> advance(job));
        }

        /** Whatever goes wrong, the place is given back and the request ends: nobody else would end it. */
        private synchronized void step(Runnable work) {
            if (closed.get()) {
                return;
            }
            try (JobLog ignored = JobLog.of(jobId)) {
                work.run();
            } catch (UncheckedIOException ex) {
                // The reader has gone. The container closes the connection.
                release();
            } catch (IllegalStateException ex) {
                log.warn("Could not send the state of job {}", jobId, ex);
                release();
                emitter.completeWithError(ex);
            } catch (RuntimeException ex) {
                log.error("Could not follow job {}", jobId, ex);
                complete();
            }
        }

        private void advance(Job job) {
            Seen seen = new Seen(job.status(), job.attempts(), job.resultVersionId(), job.errorCode());
            if (!Objects.equals(seen, last)) {
                send(SseEmitter.event().name("job").data(messages.describe(job), MediaType.APPLICATION_JSON));
                last = seen;
            } else if (System.nanoTime() - lastSent >= settings.heartbeat().toNanos()) {
                send(SseEmitter.event().comment("heartbeat"));
            }
            if (job.status().isFinished() || System.nanoTime() >= end) {
                complete();
            }
        }

        private void send(SseEmitter.SseEventBuilder event) {
            try {
                emitter.send(event);
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
            lastSent = System.nanoTime();
        }

        void complete() {
            release();
            emitter.complete();
        }

        /** Gives the place back, once, however the stream ended. */
        private void release() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            ScheduledFuture<?> scheduled = task;
            if (scheduled != null) {
                scheduled.cancel(false);
            }
            open.remove(this);
            openByUser.computeIfPresent(userId, (user, count) -> count > 1 ? count - 1 : null);
        }
    }
}
