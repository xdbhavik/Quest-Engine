package com.questengine.shared.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.TEXT_HTML;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.OpenTestEndpoints;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;

@WebMvcTest(ErrorTestController.class)
@Import(OpenTestEndpoints.class)
class ApiErrorHandlingTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper json;

    @Test
    void validationErrorsNameEveryField() throws Exception {
        JsonNode error = expectError(post("/api/test/body").contentType(APPLICATION_JSON)
                .content("{\"title\":\" \",\"minutes\":0}"), 400, "VALIDATION_FAILED");
        assertThat(error.at("/details/fields").findValuesAsText("field")).containsExactlyInAnyOrder("title", "minutes");
        assertThat(error.at("/details/fields/0/message").asText()).isNotBlank();
    }

    @Test
    void parameterValidationNamesTheParameter() throws Exception {
        JsonNode error = expectError(get("/api/test/param?page=9"), 400, "VALIDATION_FAILED");
        assertThat(error.at("/details/fields/0/field").asText()).isEqualTo("page");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"title\":", "", "[]", "{\"title\":\"a\",\"minutes\":\"x\"}",
            "{\"title\":\"a\",\"minutes\":1,\"unknown\":true}"})
    void malformedJson(String body) throws Exception {
        expectError(post("/api/test/body").contentType(APPLICATION_JSON).content(body), 400, "MALFORMED_JSON");
    }

    @ParameterizedTest
    @CsvSource({
            "/api/test/missing, 404, NOT_FOUND",
            "/api/no-such-path, 404, NOT_FOUND",
            "/api/test/conflict, 409, CONFLICT",
            "/api/test/duplicate, 409, CONFLICT",
            "/api/test/integrity, 500, INTERNAL_ERROR",
            "/api/test/unexpected, 500, INTERNAL_ERROR",
            "/api/test/param, 400, BAD_REQUEST",
            "/api/test/param?page=x, 400, BAD_REQUEST",
            "/api/test/body, 405, METHOD_NOT_ALLOWED",
    })
    void everyFailureUsesTheEnvelope(String path, int status, String code) throws Exception {
        expectError(get(path), status, code);
    }

    @Test
    void wrongContentType() throws Exception {
        expectError(post("/api/test/body").contentType(TEXT_HTML).content("x"), 415, "UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void conflictCarriesDetails() throws Exception {
        JsonNode error = expectError(get("/api/test/conflict"), 409, "CONFLICT");
        assertThat(error.get("message").asText()).isEqualTo("The node is locked.");
        assertThat(error.at("/details/state").asText()).isEqualTo("LOCKED");
    }

    @Test
    void clientsAskingForHtmlStillGetTheEnvelope() throws Exception {
        expectError(get("/api/test/unexpected").accept(TEXT_HTML), 500, "INTERNAL_ERROR");
    }

    private JsonNode expectError(RequestBuilder request, int status, String code) throws Exception {
        MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
        String body = response.getContentAsString();
        assertThat(response.getStatus()).as(body).isEqualTo(status);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(response.getHeader("X-Request-Id")).isNotBlank();
        assertThat(body).doesNotContain(ErrorTestController.SECRET, "Exception", "\tat ", "com.questengine");
        JsonNode error = json.readTree(body);
        assertThat(error.fieldNames()).toIterable().containsExactlyInAnyOrder("code", "message", "details");
        assertThat(error.get("code").asText()).isEqualTo(code);
        assertThat(error.get("message").asText()).isNotBlank();
        assertThat(error.get("details").isObject()).isTrue();
        return error;
    }
}
