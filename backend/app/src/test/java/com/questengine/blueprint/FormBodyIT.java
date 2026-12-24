package com.questengine.blueprint;

import static com.questengine.ApiClient.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import jakarta.servlet.Filter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;

/**
 * A form body is never turned into parameters. The answer of an anonymous caller is 403 either way, so a filter placed
 * before security records what it would have seen.
 */
class FormBodyIT extends RoadmapApiTest {

    private static final Map<String, String> FORM = Map.of("Content-Type", "application/x-www-form-urlencoded");
    private static final List<Integer> PARAMETERS = new CopyOnWriteArrayList<>();

    @TestConfiguration(proxyBeanMethods = false)
    static class Probe {

        /** After the filters that wrap the request, and before the security chain at -100. */
        @Bean
        FilterRegistrationBean<Filter> parameterProbe() {
            FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>((request, response, chain) -> {
                PARAMETERS.add(request.getParameterMap().size());
                chain.doFilter(request, response);
            });
            registration.setOrder(-200);
            return registration;
        }
    }

    @BeforeEach
    void forget() {
        PARAMETERS.clear();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUT", "PATCH", "DELETE"})
    void aFormBodyIsNotParsed(String method) throws Exception {
        String path = "/api/roadmaps/" + UUID.randomUUID() + "/draft";

        var response = new ApiClient(port).send(method, path, "a=1&b=2", FORM);

        assertError(response, 403, "FORBIDDEN");
        assertThat(PARAMETERS).containsExactly(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUT", "PATCH"})
    void aLargeAnonymousFormIsRefusedBySize(String method) throws Exception {
        String path = "/api/roadmaps/" + UUID.randomUUID() + "/draft";
        String form = "a&".repeat(2 * 1024 * 1024);

        var response = new ApiClient(port).send(method, path, form, FORM);

        assertError(response, 413, "PAYLOAD_TOO_LARGE");
        assertThat(PARAMETERS).isEmpty();
    }
}
