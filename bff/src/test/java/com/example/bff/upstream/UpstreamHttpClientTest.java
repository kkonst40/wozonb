package com.example.bff.upstream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpstreamHttpClientTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private HttpServer server;
    private java.util.concurrent.ExecutorService executor;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    @Test
    void sendsQueryHeadersAndBodyAndParsesJson() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> rawQuery = new AtomicReference<>();
        AtomicReference<String> header = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        String baseUrl = start(exchange -> {
            method.set(exchange.getRequestMethod());
            rawQuery.set(exchange.getRequestURI().getRawQuery());
            header.set(exchange.getRequestHeaders().getFirst("X-Test"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 200, "{\"name\":\"Alice\"}", "application/json");
        });
        UpstreamHttpClient client = client(baseUrl, Duration.ofSeconds(2));

        UpstreamHttpClient.Response response = client.post(
                "/v1/things",
                Map.of(
                        "q", "hello world",
                        "page", 1,
                        "email", "alice+tag@example.com",
                        "tag key", "a+b c"
                ),
                Map.of("X-Test", "value"),
                Map.of("email", "alice@example.com")
        );
        Map<?, ?> parsed = client.read(client.requireBody(response), Map.class);

        assertEquals("POST", method.get());
        assertTrue(rawQuery.get().contains("q=hello%20world"));
        assertTrue(rawQuery.get().contains("page=1"));
        assertTrue(rawQuery.get().contains("email=alice%2Btag%40example.com"));
        assertTrue(rawQuery.get().contains("tag%20key=a%2Bb%20c"));
        assertFalse(rawQuery.get().contains("+"));
        assertEquals("value", header.get());
        assertTrue(body.get().contains("alice@example.com"));
        assertEquals("Alice", parsed.get("name"));
        assertEquals(1.0, meterRegistry.get("bff.upstream.requests")
                .tag("upstream", "test-service")
                .tag("result", "success")
                .counter()
                .count());
    }

    @Test
    void mapsProblemDetailAndPaymentStyleErrors() throws IOException {
        String baseUrl = start(exchange -> {
            if (exchange.getRequestURI().getPath().contains("problem")) {
                respond(exchange, 409, """
                        {"code":"duplicate_email","detail":"Email already exists"}
                        """, "application/problem+json");
            } else {
                respond(exchange, 404, """
                        {"error":"not_found","message":"Payment not found"}
                        """, "application/json");
            }
        });
        UpstreamHttpClient client = client(baseUrl, Duration.ofSeconds(2));

        UpstreamHttpException problem = assertThrows(
                UpstreamHttpException.class,
                () -> client.requireBody(client.get("/problem", Map.of(), Map.of()))
        );
        assertEquals(409, problem.status());
        assertEquals("duplicate_email", problem.code());
        assertEquals("Email already exists", problem.getMessage());

        UpstreamHttpException payment = assertThrows(
                UpstreamHttpException.class,
                () -> client.requireBody(client.get("/payment", Map.of(), Map.of()))
        );
        assertEquals(404, payment.status());
        assertEquals("not_found", payment.code());
        assertEquals("Payment not found", payment.getMessage());

        UpstreamHttpException noBody = assertThrows(
                UpstreamHttpException.class,
                () -> client.requireBody(new UpstreamHttpClient.Response(400, null))
        );
        assertEquals("validation_error", noBody.code());
    }

    @Test
    void mapsPlainProblemDetailAndFallbackStatusCodes() throws IOException {
        String baseUrl = start(exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/plain")) {
                respond(exchange, 404, """
                        {"type":"about:blank","title":"Not Found","status":404,"detail":"Notification not found"}
                        """, "application/problem+json");
            } else if (path.equals("/no-detail")) {
                respond(exchange, 409, """
                        {"code":"conflict"}
                        """, "application/problem+json");
            } else {
                respond(exchange, 422, "not-json", "text/plain");
            }
        });
        UpstreamHttpClient client = client(baseUrl, Duration.ofSeconds(2));

        UpstreamHttpException plain = assertThrows(
                UpstreamHttpException.class,
                () -> client.requireBody(client.get("/plain", Map.of(), Map.of()))
        );
        assertEquals(404, plain.status());
        assertEquals("not_found", plain.code());
        assertEquals("Notification not found", plain.getMessage());

        UpstreamHttpException noDetail = assertThrows(
                UpstreamHttpException.class,
                () -> client.requireBody(client.get("/no-detail", Map.of(), Map.of()))
        );
        assertEquals(409, noDetail.status());
        assertEquals("conflict", noDetail.code());
        assertEquals("Upstream request failed with HTTP 409", noDetail.getMessage());

        UpstreamHttpException fallback = assertThrows(
                UpstreamHttpException.class,
                () -> client.requireBody(client.get("/other", Map.of(), Map.of()))
        );
        assertEquals(422, fallback.status());
        assertEquals("upstream_error", fallback.code());
        assertEquals("Upstream request failed with HTTP 422", fallback.getMessage());
        assertEquals(3.0, meterRegistry.get("bff.upstream.requests")
                .tag("upstream", "test-service")
                .tag("result", "client_error")
                .counter()
                .count());
    }

    @Test
    void handlesEmptySuccessBodiesUnavailableConnectionsAndJsonTrees() throws IOException {
        String baseUrl = start(exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        UpstreamHttpClient client = client(baseUrl, Duration.ofSeconds(2));

        UpstreamHttpClient.Response empty = client.delete("/empty", Map.of(), Map.of());
        assertEquals(204, empty.status());
        assertEquals("", client.requireBody(empty));
        assertEquals(1.0, meterRegistry.get("bff.upstream.requests")
                .tag("upstream", "test-service")
                .tag("result", "success")
                .counter()
                .count());

        assertThrows(
                UpstreamFailureException.class,
                () -> client.read("", Map.class)
        );
        assertThrows(
                UpstreamFailureException.class,
                () -> client.readTree("not-json")
        );
        assertThrows(
                UpstreamFailureException.class,
                () -> client.readTree("")
        );
        assertEquals(1, client.readTree("{\"value\":1}").get("value").asInt());

        server.stop(0);
        server = null;
        UpstreamFailureException unavailable = assertThrows(
                UpstreamFailureException.class,
                () -> client.get("/down", Map.of(), Map.of())
        );
        assertEquals(UpstreamFailureException.Kind.UNAVAILABLE, unavailable.kind());
        assertEquals(1.0, meterRegistry.get("bff.upstream.requests")
                .tag("upstream", "test-service")
                .tag("result", "unavailable")
                .counter()
                .count());
    }

    @Test
    void mapsServerErrorsTimeoutsAndInvalidResponses() throws IOException {
        String baseUrl = start(exchange -> {
            if (exchange.getRequestURI().getPath().contains("slow")) {
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
                respond(exchange, 200, "{}", "application/json");
            } else if (exchange.getRequestURI().getPath().contains("bad-json")) {
                respond(exchange, 200, "not-json", "application/json");
            } else {
                respond(exchange, 503, "{\"error\":\"down\"}", "application/json");
            }
        });
        UpstreamHttpClient client = client(baseUrl, Duration.ofMillis(500));

        UpstreamFailureException serverError = assertThrows(
                UpstreamFailureException.class,
                () -> client.requireBody(client.get("/error", Map.of(), Map.of()))
        );
        assertEquals(UpstreamFailureException.Kind.UPSTREAM_ERROR, serverError.kind());

        UpstreamFailureException timeout = assertThrows(
                UpstreamFailureException.class,
                () -> client.get("/slow", Map.of(), Map.of())
        );
        assertEquals(UpstreamFailureException.Kind.TIMEOUT, timeout.kind());

        UpstreamHttpClient.Response badJson = client.get("/bad-json", Map.of(), Map.of());
        UpstreamFailureException invalid = assertThrows(
                UpstreamFailureException.class,
                () -> client.read(client.requireBody(badJson), Map.class)
        );
        assertEquals(UpstreamFailureException.Kind.INVALID_RESPONSE, invalid.kind());
        assertNotNull(meterRegistry.get("bff.upstream.requests").tag("result", "timeout").counter());
        assertEquals(1.0, meterRegistry.get("bff.upstream.requests")
                .tag("upstream", "test-service")
                .tag("result", "server_error")
                .counter()
                .count());
        assertEquals(1.0, meterRegistry.get("bff.upstream.requests")
                .tag("upstream", "test-service")
                .tag("result", "timeout")
                .counter()
                .count());
    }

    private UpstreamHttpClient client(String baseUrl, Duration requestTimeout) {
        return new UpstreamHttpClient(
                jsonMapper,
                meterRegistry,
                "test-service",
                baseUrl,
                Duration.ofSeconds(2),
                requestTimeout
        );
    }

    @FunctionalInterface
    private interface ExchangeHandler {
        void handle(HttpExchange exchange) throws IOException;
    }

    private String start(ExchangeHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 200);
        server.createContext("/", exchange -> {
            try {
                handler.handle(exchange);
            } catch (IOException exception) {
                exchange.close();
                throw exception;
            }
        });
        executor = java.util.concurrent.Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable);
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static void respond(HttpExchange exchange, int status, String body, String contentType)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
