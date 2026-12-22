package com.example.notification.customer;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HttpCustomerDirectoryTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsGetRequestAndParsesCustomer() throws IOException {
        UUID customerId = UUID.randomUUID();
        AtomicReference<String> requestPath = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        String baseUrl = startServer(exchange -> {
            requestPath.set(exchange.getRequestURI().getPath());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            respond(exchange, 200, """
                    {"customerId":"%s","email":"customer-%s@example.com"}
                    """.formatted(customerId, customerId));
        });

        CustomerContact contact = directory(baseUrl).lookup(customerId);

        assertEquals(customerId, contact.customerId());
        assertEquals("customer-" + customerId + "@example.com", contact.email());
        assertEquals("/v1/customers/" + customerId, requestPath.get());
        assertEquals("Bearer local-dev-token", authorization.get());
    }

    @Test
    void treatsServiceUnavailableAsTransient() throws IOException {
        UUID customerId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> respond(
                exchange,
                503,
                """
                        {"error":{"code":"unavailable","message":"try later"}}
                        """
        ));

        assertThrows(
                TransientCustomerDirectoryException.class,
                () -> directory(baseUrl).lookup(customerId)
        );
    }

    @Test
    void treatsBadRequestAsPermanent() throws IOException {
        UUID customerId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> respond(
                exchange,
                400,
                """
                        {"error":{"code":"validation_error","message":"customerId must be a UUID"}}
                        """
        ));

        assertThrows(
                PermanentCustomerDirectoryException.class,
                () -> directory(baseUrl).lookup(customerId)
        );
    }

    @Test
    void rejectsResponseForAnotherCustomer() throws IOException {
        UUID customerId = UUID.randomUUID();
        UUID otherCustomerId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> respond(exchange, 200, """
                {"customerId":"%s","email":"customer-%s@example.com"}
                """.formatted(otherCustomerId, otherCustomerId)));

        assertThrows(
                PermanentCustomerDirectoryException.class,
                () -> directory(baseUrl).lookup(customerId)
        );
    }

    @Test
    void rejectsBlankEmail() throws IOException {
        UUID customerId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> respond(exchange, 200, """
                {"customerId":"%s","email":" "}
                """.formatted(customerId)));

        assertThrows(
                PermanentCustomerDirectoryException.class,
                () -> directory(baseUrl).lookup(customerId)
        );
    }

    @Test
    void treatsNotFoundAsPermanent() throws IOException {
        UUID customerId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> respond(exchange, 404, "{}"));

        assertThrows(
                PermanentCustomerDirectoryException.class,
                () -> directory(baseUrl).lookup(customerId)
        );
    }

    @Test
    void treatsTooManyRequestsAsTransient() throws IOException {
        UUID customerId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> respond(exchange, 429, "{}"));

        assertThrows(
                TransientCustomerDirectoryException.class,
                () -> directory(baseUrl).lookup(customerId)
        );
    }

    @Test
    void treatsRequestTimeoutAndPreconditionFailedAsTransient() throws IOException {
        UUID customerId = UUID.randomUUID();
        for (int status : new int[]{408, 425}) {
            String baseUrl = startServer(exchange -> respond(exchange, status, "{}"));
            assertThrows(
                    TransientCustomerDirectoryException.class,
                    () -> directory(baseUrl).lookup(customerId),
                    "HTTP " + status + " should be transient"
            );
            stopServer();
            server = null;
        }
    }

    @Test
    void rejectsInvalidJson() throws IOException {
        UUID customerId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> respond(exchange, 200, "not-json"));

        assertThrows(
                PermanentCustomerDirectoryException.class,
                () -> directory(baseUrl).lookup(customerId)
        );
    }

    @Test
    void rejectsMissingOrMalformedFields() throws IOException {
        UUID customerId = UUID.randomUUID();
        String[] bodies = {
                """
                {"email":"customer@example.com"}
                """,
                """
                {"customerId":"%s"}
                """.formatted(customerId),
                """
                {"customerId":"not-a-uuid","email":"customer@example.com"}
                """,
                """
                {"customerId":42,"email":"customer@example.com"}
                """,
                """
                {"customerId":"%s","email":42}
                """.formatted(customerId)
        };

        for (String body : bodies) {
            String baseUrl = startServer(exchange -> respond(exchange, 200, body));
            assertThrows(
                    PermanentCustomerDirectoryException.class,
                    () -> directory(baseUrl).lookup(customerId),
                    "Body should be rejected: " + body
            );
            stopServer();
        }
    }

    @Test
    void rejectsNullCustomerId() {
        assertThrows(NullPointerException.class, () -> new StubCustomerDirectory().lookup(null));
    }

    @Test
    void rejectsInvalidConstructorArguments() {
        assertThrows(IllegalArgumentException.class, () -> new HttpCustomerDirectory(
                jsonMapper, " ", "token", Duration.ofSeconds(1), Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new HttpCustomerDirectory(
                jsonMapper, "http://localhost", "token", Duration.ZERO, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new HttpCustomerDirectory(
                jsonMapper, "http://localhost", "token", Duration.ofSeconds(1), Duration.ZERO));
    }

    private HttpCustomerDirectory directory(String baseUrl) {
        return new HttpCustomerDirectory(
                jsonMapper,
                baseUrl,
                "local-dev-token",
                Duration.ofSeconds(2),
                Duration.ofSeconds(2)
        );
    }

    private String startServer(ExchangeHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/customers", exchange -> {
            try {
                handler.handle(exchange);
            } finally {
                exchange.close();
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, payload.length);
        exchange.getResponseBody().write(payload);
    }

    @FunctionalInterface
    private interface ExchangeHandler {
        void handle(HttpExchange exchange) throws IOException;
    }
}
