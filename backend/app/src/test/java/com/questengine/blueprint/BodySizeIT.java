package com.questengine.blueprint;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import java.io.ByteArrayInputStream;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The request body limits of the backend itself, without the proxy. */
class BodySizeIT extends RoadmapApiTest {

    private static final int DEFAULT_LIMIT = 64 * 1024;
    private static final int DRAFT_LIMIT = 4 * 1024 * 1024;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void theDefaultLimitIsExact(boolean chunked) throws Exception {
        ApiClient ann = signIn("ann");

        HttpResponse<String> atLimit = send(ann, "POST", "/api/roadmaps", title(DEFAULT_LIMIT), chunked);
        assertThat(atLimit.statusCode()).as(atLimit.body()).isEqualTo(201);

        assertError(send(ann, "POST", "/api/roadmaps", title(DEFAULT_LIMIT + 1), chunked), 413, "PAYLOAD_TOO_LARGE");
        assertThat(count("roadmaps")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aDraftGetsMoreRoom(boolean chunked) throws Exception {
        ApiClient ann = signIn("ann");
        String path = "/api/roadmaps/" + UUID.randomUUID() + "/draft";
        String draft = "{\"baseVersionId\":null,\"nodes\":[],\"edges\":[]";

        // Within the limit the request is read and answered, here with 404 as there is no such roadmap.
        assertError(send(ann, "PUT", path, padded(draft, DRAFT_LIMIT), chunked), 404, "NOT_FOUND");
        assertError(send(ann, "PUT", path, padded(draft, DRAFT_LIMIT + 1), chunked), 413, "PAYLOAD_TOO_LARGE");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void onlySavingADraftGetsMoreRoom(boolean chunked) throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        String body = title(DEFAULT_LIMIT + 1);

        assertError(send(ann, "PATCH", "/api/roadmaps/" + id, body, chunked), 413, "PAYLOAD_TOO_LARGE");
        assertThat(roadmapRow(id)).containsEntry("title", "Learn C++");
    }

    /** A declared length is refused at once, whether or not anything would have read the body. */
    @ParameterizedTest
    @CsvSource({"PATCH, draft", "PUT, draft/more", "POST, draft"})
    void anotherMethodOrPathByTheDraftGetsNoMoreRoom(String method, String path) throws Exception {
        ApiClient ann = signIn("ann");

        String route = "/api/roadmaps/" + UUID.randomUUID() + "/" + path;

        assertError(send(ann, method, route, title(DEFAULT_LIMIT + 1), false),
                413, "PAYLOAD_TOO_LARGE");
    }

    @Test
    void theLimitAppliesBeforeSignIn() throws Exception {
        assertError(new ApiClient(port).post("/api/auth/register", title(DEFAULT_LIMIT + 1)), 413,
                "PAYLOAD_TOO_LARGE");
    }

    @Test
    void aBodyFarOverTheLimitStillGetsAnAnswer() throws Exception {
        ApiClient ann = signIn("ann");

        assertError(send(ann, "POST", "/api/roadmaps", title(8 * 1024 * 1024), false), 413, "PAYLOAD_TOO_LARGE");
    }

    /** Nothing reads a form body, so one of undeclared length is refused for its type, and a declared one by size. */
    @Test
    void aFormBodyOverTheLimitChangesNothing() throws Exception {
        ApiClient ann = signIn("ann");
        String id = create(ann);
        Map<String, String> headers = new HashMap<>(ann.csrfHeaders());
        headers.put("Content-Type", "application/x-www-form-urlencoded");
        String form = "title=" + "a".repeat(DEFAULT_LIMIT);

        assertError(ann.send("PATCH", "/api/roadmaps/" + id, chunked(form), headers), 415, "UNSUPPORTED_MEDIA_TYPE");
        assertError(ann.send("PATCH", "/api/roadmaps/" + id, form, headers), 413, "PAYLOAD_TOO_LARGE");
        assertThat(roadmapRow(id)).containsEntry("title", "Learn C++");
    }

    @ParameterizedTest
    @ValueSource(strings = {"application/x-www-form-urlencoded", "text/plain", "application/octet-stream", "nonsense"})
    void onlyAJsonDraftGetsMoreRoom(String contentType) throws Exception {
        ApiClient ann = signIn("ann");
        Map<String, String> headers = new HashMap<>(ann.csrfHeaders());
        headers.put("Content-Type", contentType);

        assertError(ann.send("PUT", "/api/roadmaps/" + UUID.randomUUID() + "/draft", title(DEFAULT_LIMIT + 1),
                headers), 413, "PAYLOAD_TOO_LARGE");
    }

    @Test
    void aJsonContentTypeMayCarryParameters() throws Exception {
        ApiClient ann = signIn("ann");
        Map<String, String> headers = new HashMap<>(ann.csrfHeaders());
        headers.put("Content-Type", "Application/JSON;charset=UTF-8");

        assertError(ann.send("PUT", "/api/roadmaps/" + UUID.randomUUID() + "/draft",
                padded("{\"baseVersionId\":null,\"nodes\":[],\"edges\":[]", DRAFT_LIMIT), headers), 404,
                "NOT_FOUND");
    }

    /** Tomcat reads a form POST itself, so its own limit has to hold where the counted stream is not used. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aChunkedFormPostOverTheLimitChangesNothing(boolean withCsrfHeader) throws Exception {
        ApiClient ann = signIn("ann");
        Map<String, String> headers = new HashMap<>(withCsrfHeader ? ann.csrfHeaders() : Map.of());
        headers.put("Content-Type", "application/x-www-form-urlencoded");
        String form = "title=" + "a".repeat(DEFAULT_LIMIT) + "&_csrf=" + ann.cookie(ApiClient.CSRF_COOKIE);

        HttpResponse<String> response = ann.send("POST", "/api/roadmaps", chunked(form), headers);

        // With the header the content type is refused. Without it, a token past the limit is never read.
        if (withCsrfHeader) {
            assertError(response, 415, "UNSUPPORTED_MEDIA_TYPE");
        } else {
            assertError(response, 403, "FORBIDDEN");
        }
        assertThat(count("roadmaps")).isZero();
    }

    private static HttpResponse<String> send(ApiClient client, String method, String path, String body,
            boolean chunked) throws Exception {
        return client.send(method, path, chunked ? chunked(body) : body, client.csrfHeaders());
    }

    /** A publisher that does not know its length is sent in chunks, without Content-Length. */
    private static BodyPublisher chunked(String body) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(bytes));
    }

    private static String title(int size) {
        return padded("{\"title\":\"a\"", size);
    }

    /** Closes the object after enough spaces to make the body exactly this many bytes. */
    private static String padded(String openObject, int size) {
        return openObject + " ".repeat(size - openObject.length() - 1) + "}";
    }
}
