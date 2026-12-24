package com.questengine;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.shared.error.ErrorTestController;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.web.filter.OncePerRequestFilter;

/** Runs the whole app over HTTP against real PostgreSQL. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@AutoConfigureObservability(tracing = false)
@Import({PostgresContainer.class, OpenTestEndpoints.class, ErrorTestController.class,
        ObservabilityIT.FailingFilter.class})
@ExtendWith(OutputCaptureExtension.class)
class ObservabilityIT {

    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();

    @LocalServerPort
    private int port;
    @LocalManagementPort
    private int managementPort;

    @Test
    void healthReachesTheDatabase() throws Exception {
        HttpResponse<String> response = get(port, "/api/health", null);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json.readTree(response.body()).get("status").asText()).isEqualTo("UP");
        assertThat(get(managementPort, "/actuator/health/readiness", null).statusCode()).isEqualTo(200);
    }

    @Test
    void safeRequestIdIsReused() throws Exception {
        assertThat(requestId(get(port, "/api/health", "client-id-123"))).isEqualTo("client-id-123");
    }

    @ParameterizedTest
    @ValueSource(strings = {"short", "has spaces in it", "quote\"injection", "<script>alert</script>"})
    void unsafeRequestIdIsReplaced(String supplied) throws Exception {
        assertThat(requestId(get(port, "/api/health", supplied))).isNotEqualTo(supplied).hasSize(36);
    }

    @Test
    void eachRequestGetsItsOwnId() throws Exception {
        assertThat(requestId(get(port, "/api/health", null)))
                .isNotEqualTo(requestId(get(port, "/api/health", null)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/test/unexpected", "/api/fail-in-filter"})
    void everyLineOfAFailedRequestIsJsonWithItsId(String path, CapturedOutput output) throws Exception {
        String id = "failed-request-" + path.length();
        int before = output.getOut().length();
        HttpResponse<String> response = get(port, path, id);

        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(requestId(response)).isEqualTo(id);
        JsonNode error = json.readTree(response.body());
        assertThat(error.get("code").asText()).isEqualTo("INTERNAL_ERROR");
        assertThat(response.body()).doesNotContain(ErrorTestController.SECRET, "Exception");

        // The completion line is written just after the response is sent.
        List<String> lines = List.of();
        for (int i = 0; i < 50; i++) {
            lines = output.getOut().substring(before).lines().filter(line -> !line.isBlank()).toList();
            if (lines.stream().anyMatch(line -> line.contains("Request completed"))) {
                break;
            }
            Thread.sleep(20);
        }
        assertThat(lines).anyMatch(line -> line.contains(ErrorTestController.SECRET))
                .anyMatch(line -> line.contains("Request completed"));
        for (String line : lines) {
            assertThat(json.readTree(line).path("requestId").asText()).as(line).isEqualTo(id);
        }
    }

    @Test
    void metricsGiveP50AndP95PerEndpoint() throws Exception {
        for (int i = 0; i < 20; i++) {
            get(port, "/api/health", null);
        }
        String metrics = get(managementPort, "/actuator/prometheus", null).body();
        double p50 = quantile(metrics, "/api/health", 0.50);
        double p95 = quantile(metrics, "/api/health", 0.95);
        assertThat(p50).isPositive().isFinite();
        assertThat(p95).isGreaterThanOrEqualTo(p50).isFinite();
    }

    @Test
    void metricsAreNotOnThePublicPort() throws Exception {
        assertThat(get(port, "/actuator/prometheus", null).statusCode()).isEqualTo(404);
    }

    /** The smallest bucket bound that covers the quantile, which is what histogram_quantile works from. */
    private static double quantile(String metrics, String uri, double q) {
        Matcher bucket = Pattern.compile("(?m)^http_server_requests_seconds_bucket\\{(.*)} (\\S+)$").matcher(metrics);
        TreeMap<Double, Double> counts = new TreeMap<>();
        while (bucket.find()) {
            if (bucket.group(1).contains("uri=\"" + uri + "\"")) {
                Matcher le = Pattern.compile("le=\"([^\"]+)\"").matcher(bucket.group(1));
                assertThat(le.find()).isTrue();
                double bound = le.group(1).equals("+Inf") ? Double.POSITIVE_INFINITY : Double.parseDouble(le.group(1));
                counts.put(bound, Double.parseDouble(bucket.group(2)));
            }
        }
        assertThat(counts).as("latency buckets for " + uri).isNotEmpty();
        double target = q * counts.lastEntry().getValue();
        return counts.entrySet().stream().filter(e -> e.getValue() >= target).findFirst().orElseThrow().getKey();
    }

    private static String requestId(HttpResponse<?> response) {
        return response.headers().firstValue("X-Request-Id").orElseThrow();
    }

    private HttpResponse<String> get(int port, String path, String requestId) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (requestId != null) {
            request.header("X-Request-Id", requestId);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FailingFilter {

        @Bean
        OncePerRequestFilter failingFilter() {
            return new OncePerRequestFilter() {
                @Override
                protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                        FilterChain chain) throws java.io.IOException, jakarta.servlet.ServletException {
                    if (request.getRequestURI().equals("/api/fail-in-filter")) {
                        throw new IllegalStateException(ErrorTestController.SECRET);
                    }
                    chain.doFilter(request, response);
                }
            };
        }
    }
}
