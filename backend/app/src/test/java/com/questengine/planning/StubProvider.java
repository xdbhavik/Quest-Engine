package com.questengine.planning;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A model provider on this computer. It keeps every request and answers as the test says. */
final class StubProvider implements AutoCloseable {

    record Received(String method, String path, Headers headers, JsonNode body) {

        /** Whichever header it came in. */
        String key() {
            return headers.containsKey("x-api-key") ? headers.getFirst("x-api-key")
                    : headers.getFirst("Authorization").replace("Bearer ", "");
        }
    }

    interface Reply {
        void send(HttpExchange exchange) throws IOException;
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ThreadLocal<Received> CURRENT = new ThreadLocal<>();

    private final HttpServer server;
    private final ExecutorService threads = Executors.newCachedThreadPool();
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private volatile Reply reply = json(200, "{}");

    StubProvider() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        server.setExecutor(threads);
        server.createContext("/", exchange -> {
            try (exchange) {
                Received request = new Received(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                        exchange.getRequestHeaders(), JSON.readTree(exchange.getRequestBody().readAllBytes()));
                received.add(request);
                CURRENT.set(request);
                reply.send(exchange);
            }
        });
        server.start();
    }

    /** The request that a reply is for, on the thread that sends it. */
    static Received current() {
        return CURRENT.get();
    }

    String address() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    void replies(Reply next) {
        reply = next;
    }

    void replies(int status, String body) {
        reply = json(status, body);
    }

    Reply reply() {
        return reply;
    }

    List<Received> received() {
        return received;
    }

    Received only() {
        if (received.size() != 1) {
            throw new AssertionError("Expected one request, not " + received.size());
        }
        return received.getFirst();
    }

    static Reply json(int status, String body) {
        return exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        };
    }

    @Override
    public void close() {
        server.stop(0);
        threads.shutdownNow();
    }
}
