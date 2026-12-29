package com.questengine.planning;

import java.util.concurrent.atomic.AtomicReference;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** A handler for GENERATE jobs that does what the test says. No model is called. */
class FakeHandler implements JobHandler {

    /** What the next run does. */
    interface Work {
        JobOutcome run(Job job) throws Exception;
    }

    private final AtomicReference<Work> work = new AtomicReference<>();

    FakeHandler() {
        reset();
    }

    void reset() {
        will(job -> new JobOutcome.Succeeded(null));
    }

    void will(Work next) {
        work.set(next);
    }

    @Override
    public JobKind kind() {
        return JobKind.GENERATE;
    }

    @Override
    public JobOutcome handle(Job job) throws Exception {
        return work.get().run(job);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Beans {

        @Bean
        FakeHandler fakeHandler() {
            return new FakeHandler();
        }
    }
}
