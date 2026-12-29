package com.questengine.planning;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs one call to a provider with an HTTP client and a thread of its own, which end with it. So nothing that has held
 * one key is there when the next is used.
 */
final class OneCall {

    interface Work<T> {
        T with(HttpClient http) throws Exception;
    }

    private static final Duration CONNECT = Duration.ofSeconds(10);

    private OneCall() {
    }

    /**
     * On a thread of its own, so that the limit holds for everything: looking up the address, connecting, and an answer
     * that comes in drop by drop, which no timeout of the HTTP client covers.
     *
     * @throws InterruptedException if the caller was interrupted. The call is then broken off
     */
    static <T> T within(Duration limit, Work<T> work)
            throws InterruptedException, TimeoutException, ExecutionException {
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(limit.compareTo(CONNECT) < 0 ? limit : CONNECT)
                // Following one could take the key to another host.
                .followRedirects(HttpClient.Redirect.NEVER)
                // Nor one that the system names. There is no cookie store unless one is set.
                .proxy(HttpClient.Builder.NO_PROXY)
                .build();
        FutureTask<T> task = new FutureTask<>(() -> work.with(http));
        Thread.ofVirtual().name("model-call").start(task);
        try {
            return task.get(limit.toNanos(), TimeUnit.NANOSECONDS);
        } finally {
            task.cancel(true);
            http.shutdownNow();
        }
    }
}
