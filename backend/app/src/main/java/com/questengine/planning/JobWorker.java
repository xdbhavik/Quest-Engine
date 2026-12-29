package com.questengine.planning;

import com.questengine.shared.config.QuestEngineProperties;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * Claims queued jobs and runs them, a few at a time on each instance. A claim is safe without a scheduler lock, so every
 * instance polls. No transaction or database connection is held while a job's work runs.
 */
@Component
class JobWorker implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(JobWorker.class);
    private static final JobOutcome NOT_SAVED = new JobOutcome.Failed("RESULT_NOT_SAVED", null);

    private final JobStore store;
    private final QuestEngineProperties.Jobs settings;
    private final Map<JobKind, JobHandler> handlers = new EnumMap<>(JobKind.class);
    private final Semaphore free;
    private final Set<Run> active = ConcurrentHashMap.newKeySet();

    private ScheduledExecutorService poller;
    // Its own threads, so that work which keeps a worker thread busy cannot stop its lease being renewed. One for each
    // job at work, because a renewal waits while its job's result is being saved and must not hold up another's.
    private ScheduledExecutorService renewer;
    private ExecutorService runners;
    private volatile boolean running;

    JobWorker(JobStore store, QuestEngineProperties properties, List<JobHandler> available) {
        this.store = store;
        this.settings = properties.jobs();
        this.free = new Semaphore(settings.workers());
        for (JobHandler handler : available) {
            if (!handler.enabled()) {
                log.info("{} jobs are not worked on: their handler is switched off", handler.kind());
                continue;
            }
            if (handlers.put(handler.kind(), handler) != null) {
                throw new IllegalStateException("Two job handlers for " + handler.kind());
            }
        }
    }

    @Override
    public void start() {
        if (running) {
            // A second poller would never be stopped.
            return;
        }
        running = true;
        if (handlers.isEmpty()) {
            return;
        }
        poller = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("job-poll").factory());
        renewer = Executors.newScheduledThreadPool(settings.workers(),
                Thread.ofPlatform().name("job-renew-", 1).factory());
        runners = Executors.newFixedThreadPool(settings.workers(), Thread.ofPlatform().name("job-", 1).factory());
        poller.scheduleWithFixedDelay(this::poll, 0, settings.poll().toNanos(), TimeUnit.NANOSECONDS);
    }

    /**
     * Stops claiming, gives running jobs a short while to finish, interrupts the rest and puts them back in the queue,
     * so that another instance takes them up without waiting for the lease to run out.
     */
    @Override
    public void stop() {
        running = false;
        if (poller == null) {
            return;
        }
        try {
            poller.shutdown();
            poller.awaitTermination(settings.shutdownWait().toMillis(), TimeUnit.MILLISECONDS);
            runners.shutdown();
            if (!runners.awaitTermination(settings.shutdownWait().toMillis(), TimeUnit.MILLISECONDS)) {
                active.forEach(Run::interruptForShutdown);
                if (!runners.awaitTermination(1, TimeUnit.SECONDS)) {
                    // Work that ignores the interrupt. Whatever it returns later is refused.
                    active.forEach(Run::release);
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            poller.shutdownNow();
            runners.shutdownNow();
            renewer.shutdownNow();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void poll() {
        try {
            while (running && free.tryAcquire()) {
                boolean started = false;
                try {
                    UUID owner = UUID.randomUUID();
                    Optional<Job> job = store.claim(handlers.keySet(), owner, settings.lease(), settings.maxAttempts());
                    if (job.isEmpty()) {
                        return;
                    }
                    Run run = new Run(job.get(), owner);
                    active.add(run);
                    try {
                        runners.execute(run);
                        started = true;
                    } catch (RejectedExecutionException ex) {
                        // The instance stopped while the claim was on its way.
                        active.remove(run);
                        // Stopping interrupts this thread, which must not break the statement that puts the job back.
                        Thread.interrupted();
                        run.release();
                    }
                } finally {
                    if (!started) {
                        free.release();
                    }
                }
            }
        } catch (RuntimeException ex) {
            // The next poll tries again. An exception that escaped would end the polling.
            log.error("Could not claim a job", ex);
        }
    }

    private static Object place(Throwable failure) {
        StackTraceElement[] trace = failure.getStackTrace();
        return trace.length > 0 ? trace[0] : "unknown";
    }

    /** One attempt at one job, under one lease. */
    private final class Run implements Runnable {

        private final Job job;
        private final UUID owner;
        private Thread working;
        private boolean begun;
        // Set once the instance is stopping and this run's work was cut off or never began.
        private boolean cutOff;

        Run(Job job, UUID owner) {
            this.job = job;
            this.owner = owner;
        }

        @Override
        public void run() {
            try (JobLog ignored = JobLog.of(job.id())) {
                attempt();
            }
        }

        private void attempt() {
            long every = settings.renewEvery().toNanos();
            ScheduledFuture<?> renewal = null;
            try {
                synchronized (this) {
                    cutOff = !running;
                    begun = !cutOff;
                    working = cutOff ? null : Thread.currentThread();
                }
                if (cutOff()) {
                    release();
                    return;
                }
                renewal = renewer.scheduleAtFixedRate(this::renew, every, every, TimeUnit.NANOSECONDS);
                JobOutcome outcome = work();
                synchronized (this) {
                    working = null;
                }
                // The lease is renewed until the outcome is recorded, which may take several tries.
                // An interrupt meant for the work must not break the statement that records it.
                Thread.interrupted();
                if (cutOff()) {
                    release();
                } else {
                    record(outcome);
                }
            } finally {
                if (renewal != null) {
                    renewal.cancel(false);
                }
                active.remove(this);
                free.release();
            }
        }

        private synchronized boolean cutOff() {
            return cutOff;
        }

        synchronized void interruptForShutdown() {
            if (working != null) {
                cutOff = true;
                working.interrupt();
                working = null;
            }
        }

        private synchronized boolean begun() {
            return begun;
        }

        /** Gives the job back. The attempt counts only if its work began, since that may have cost money. */
        void release() {
            try (JobLog ignored = JobLog.of(job.id())) {
                (begun() ? store.release(job.id(), owner, settings.maxAttempts()) : store.unclaim(job.id(), owner))
                        .ifPresent(moved -> log.info("Job {} was cut off by a shutdown and is now {}", moved.id(),
                                moved.status()));
            } catch (RuntimeException ex) {
                // The lease runs out and the job is recovered.
                log.error("Could not release job {}", job.id(), ex);
            }
        }

        private JobOutcome work() {
            try {
                JobOutcome outcome = handlers.get(job.kind()).handle(job);
                if (outcome != null) {
                    return outcome;
                }
                log.error("The handler for job {} returned nothing", job.id());
            } catch (Throwable ex) {
                // An Error too, or the job would wait for its lease to run out.
                // Only the type and the place: a message can repeat the user's input.
                log.warn("Attempt {} at job {} failed with {} at {}", job.attempts(), job.id(),
                        ex.getClass().getName(), place(ex));
            }
            return new JobOutcome.Retry("INTERNAL_ERROR", null);
        }

        /**
         * Records the outcome. A database failure that may pass is tried again, since the work may have cost money. One
         * that will happen again fails the job with a fixed error rather than have the work done once more.
         */
        private void record(JobOutcome outcome) {
            JobOutcome next = outcome;
            // No job has longer than this left, so there is no use in trying after it.
            long giveUp = System.nanoTime() + settings.deadline().toNanos();
            while (true) {
                try {
                    if (store.finish(job.id(), owner, next, settings.maxAttempts())) {
                        log.info("Attempt {} at job {} ended: {}", job.attempts(), job.id(),
                                next.getClass().getSimpleName());
                    } else {
                        log.warn("Job {} is no longer this worker's, so attempt {} was not recorded", job.id(),
                                job.attempts());
                    }
                    return;
                } catch (Throwable ex) {
                    // Only the type and the place: a message can repeat the user's input.
                    log.error("Could not record attempt {} at job {}: {} at {}", job.attempts(), job.id(),
                            ex.getClass().getName(), place(ex));
                    if (DatabaseFailures.isTransient(ex)) {
                        if (System.nanoTime() >= giveUp || !pause()) {
                            return;
                        }
                    } else if (next != NOT_SAVED) {
                        next = NOT_SAVED;
                    } else {
                        // Not even the error can be written. The lease runs out and the job is recovered.
                        return;
                    }
                }
            }
        }

        /** False if this instance is stopping and will not wait. */
        private boolean pause() {
            try {
                Thread.sleep(settings.poll());
                return true;
            } catch (InterruptedException ex) {
                return false;
            }
        }

        private void renew() {
            try (JobLog ignored = JobLog.of(job.id())) {
                if (!store.renew(job.id(), owner, settings.lease())) {
                    synchronized (this) {
                        if (working != null) {
                            log.warn("Job {} is no longer this worker's, so its work is interrupted", job.id());
                            working.interrupt();
                            working = null;
                        }
                    }
                }
            } catch (RuntimeException ex) {
                // Tried again next time. The lease outlasts a few failures.
                log.warn("Could not renew the lease of job {}", job.id(), ex);
            }
        }
    }
}
