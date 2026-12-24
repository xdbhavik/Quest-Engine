package com.questengine;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * A browser-like caller for one instance. It keeps cookies itself, so Secure cookies are still sent over plain HTTP in
 * tests, and it sends the CSRF token the way the frontend does.
 */
public class ApiClient {

    public static final String SESSION = "SESSION";
    public static final String CSRF_COOKIE = "XSRF-TOKEN";
    public static final String CSRF_HEADER = "X-XSRF-TOKEN";

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String base;
    private final Map<String, String> cookies = new LinkedHashMap<>();

    public ApiClient(int port) {
        this.base = "http://localhost:" + port;
    }

    public String cookie(String name) {
        return cookies.get(name);
    }

    public ApiClient setCookie(String name, String value) {
        cookies.put(name, value);
        return this;
    }

    public HttpResponse<String> get(String path) throws Exception {
        return send("GET", path, null, Map.of());
    }

    public HttpResponse<String> post(String path, Object body) throws Exception {
        return post(path, body, Map.of());
    }

    public HttpResponse<String> post(String path, Object body, Map<String, String> headers) throws Exception {
        return send("POST", path, body, withCsrf(headers));
    }

    public HttpResponse<String> patch(String path, Object body) throws Exception {
        return send("PATCH", path, body, withCsrf(Map.of()));
    }

    public HttpResponse<String> put(String path, Object body) throws Exception {
        return send("PUT", path, body, withCsrf(Map.of()));
    }

    public HttpResponse<String> delete(String path) throws Exception {
        return send("DELETE", path, null, withCsrf(Map.of()));
    }

    /** Sends the cookies and only the given headers. A string body is sent as it is, a publisher is used as it is,
     * and anything else is sent as JSON. */
    public HttpResponse<String> send(String method, String path, Object body, Map<String, String> headers)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + path)).method(method, publisher(body));
        if (body != null && !headers.containsKey("Content-Type")) {
            request.header("Content-Type", "application/json");
        }
        headers.forEach(request::header);
        if (!cookies.isEmpty()) {
            request.header("Cookie", cookies.entrySet().stream()
                    .map(c -> c.getKey() + "=" + c.getValue())
                    .collect(Collectors.joining("; ")));
        }
        HttpResponse<String> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
        response.headers().allValues("Set-Cookie").forEach(this::store);
        return response;
    }

    private static HttpRequest.BodyPublisher publisher(Object body) throws Exception {
        if (body == null) {
            return HttpRequest.BodyPublishers.noBody();
        }
        if (body instanceof HttpRequest.BodyPublisher ready) {
            return ready;
        }
        return HttpRequest.BodyPublishers.ofString(
                body instanceof String text ? text : JSON.writeValueAsString(body));
    }

    /** The Set-Cookie line that sets the named cookie, the last one if there are several. */
    public static String setCookieHeader(HttpResponse<?> response, String name) {
        List<String> matches = response.headers().allValues("Set-Cookie").stream()
                .filter(line -> line.startsWith(name + "="))
                .toList();
        assertThat(matches).as("Set-Cookie for " + name).isNotEmpty();
        return matches.getLast();
    }

    public static JsonNode body(HttpResponse<String> response) throws Exception {
        return JSON.readTree(response.body());
    }

    /** Asserts that the response is the shared error envelope with this status and code. */
    public static JsonNode assertError(HttpResponse<String> response, int status, String code) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
        assertThat(response.headers().firstValue("X-Request-Id")).isPresent();
        assertThat(response.body()).doesNotContain("Exception", "\tat ", "com.questengine");
        JsonNode error = body(response);
        assertThat(error.fieldNames()).toIterable().containsExactlyInAnyOrder("code", "message", "details");
        assertThat(error.get("code").asText()).isEqualTo(code);
        assertThat(error.get("message").asText()).isNotBlank();
        return error;
    }

    /** The CSRF header, for a request built by hand. */
    public Map<String, String> csrfHeaders() throws Exception {
        return withCsrf(Map.of());
    }

    private Map<String, String> withCsrf(Map<String, String> headers) throws Exception {
        if (!cookies.containsKey(CSRF_COOKIE)) {
            get("/api/me");
        }
        Map<String, String> all = new LinkedHashMap<>(headers);
        all.put(CSRF_HEADER, cookies.get(CSRF_COOKIE));
        return all;
    }

    private void store(String line) {
        String pair = line.split(";", 2)[0];
        int equals = pair.indexOf('=');
        String name = pair.substring(0, equals);
        String value = pair.substring(equals + 1);
        if (value.isEmpty() || line.contains("Max-Age=0")) {
            cookies.remove(name);
        } else {
            cookies.put(name, value);
        }
    }
}
