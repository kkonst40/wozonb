package com.example.seller;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.prometheus.metrics.export.enabled=true"
)
class ActuatorPrometheusIntegrationTest {

    @LocalServerPort
    private int port;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    void exposesPrometheusEndpointWithBuiltInMetrics() throws Exception {
        HttpResponse<String> response = get("/actuator/prometheus", null);

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("jvm_memory_used_bytes"));
        assertTrue(response.body().contains("application=\"seller-service\""));
    }

    @Test
    void exposesCustomSellerMetrics() throws Exception {
        assertEquals(200, get(
                "/v1/sellers/77777777-7777-4777-8777-777777777777",
                "Bearer local-dev-token"
        ).statusCode());
        assertEquals(404, get(
                "/v1/sellers/" + UUID.randomUUID(),
                "Bearer local-dev-token"
        ).statusCode());

        HttpResponse<String> response = get("/actuator/prometheus", null);

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("sellers_total"));
        assertTrue(body.contains("sellers_updated_total"));
        assertTrue(body.contains("sellers_lookup_total"));
        assertTrue(body.contains("result=\"found\""));
        assertTrue(body.contains("result=\"not_found\""));
    }

    @Test
    void exposesActuatorHealth() throws Exception {
        HttpResponse<String> response = get("/actuator/health", null);

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"status\":\"UP\""));
    }

    @Test
    void exposesCompatibilityHealthEndpoint() throws Exception {
        HttpResponse<String> response = get("/healthz", null);

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"status\":\"ok\""));
    }

    private HttpResponse<String> get(String path, String authorization) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + path)
        ).GET();
        if (authorization != null) {
            builder.header("Authorization", authorization);
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
