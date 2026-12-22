package com.example.product.seller;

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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HttpSellerDirectoryClientTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsAuthorizedRequestAndAcceptsExistingSeller() throws IOException {
        UUID sellerId = UUID.randomUUID();
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> requestId = new AtomicReference<>();
        AtomicReference<String> accept = new AtomicReference<>();
        String baseUrl = startServer(exchange -> {
            method.set(exchange.getRequestMethod());
            path.set(exchange.getRequestURI().getPath());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestId.set(exchange.getRequestHeaders().getFirst("X-Request-Id"));
            accept.set(exchange.getRequestHeaders().getFirst("Accept"));
            respond(exchange, 200, """
                    {"sellerId":"%s","name":"Demo Seller","email":"seller@example.com"}
                    """.formatted(sellerId));
        });

        client(baseUrl).requireSeller(sellerId);

        assertEquals("GET", method.get());
        assertEquals("/v1/sellers/" + sellerId, path.get());
        assertEquals("Bearer test-token", authorization.get());
        assertEquals("application/json", accept.get());
        assertNotNull(requestId.get());
        UUID.fromString(requestId.get());
    }

    @Test
    void stripsTrailingSlashAndOmitsAuthorizationWhenTokenIsBlank() throws IOException {
        UUID sellerId = UUID.randomUUID();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        String baseUrl = startServer(exchange -> {
            path.set(exchange.getRequestURI().getPath());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            respond(exchange, 200, """
                    {"sellerId":"%s"}
                    """.formatted(sellerId));
        });

        HttpSellerDirectoryClient client = new HttpSellerDirectoryClient(
                jsonMapper,
                baseUrl + "/",
                " ",
                Duration.ofSeconds(2),
                Duration.ofSeconds(2)
        );
        client.requireSeller(sellerId);

        assertEquals("/v1/sellers/" + sellerId, path.get());
        assertNull(authorization.get());
    }

    @Test
    void translatesNotFoundToSellerNotFound() throws IOException {
        UUID sellerId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> respond(
                exchange,
                404,
                """
                        {"code":"seller_not_found","detail":"Seller not found"}
                        """
        ));

        assertThrows(SellerNotFoundException.class, () -> client(baseUrl).requireSeller(sellerId));
    }

    @Test
    void treatsServiceErrorsAndRateLimitAsUnavailable() throws IOException {
        UUID sellerId = UUID.randomUUID();
        for (int status : new int[]{408, 425, 429, 500, 503}) {
            String baseUrl = startServer(exchange -> respond(exchange, status, "{}"));
            assertThrows(
                    SellerDirectoryUnavailableException.class,
                    () -> client(baseUrl).requireSeller(sellerId),
                    "HTTP " + status + " should be transient"
            );
            stopServer();
        }
    }

    @Test
    void translatesRequestTimeoutToUnavailable() throws IOException {
        UUID sellerId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            try {
                respond(exchange, 200, """
                        {"sellerId":"%s"}
                        """.formatted(sellerId));
            } catch (IOException ignored) {
                // The client has already timed out and closed the connection.
            }
        });
        HttpSellerDirectoryClient client = new HttpSellerDirectoryClient(
                jsonMapper,
                baseUrl,
                "test-token",
                Duration.ofSeconds(2),
                Duration.ofMillis(100)
        );

        assertThrows(SellerDirectoryUnavailableException.class, () -> client.requireSeller(sellerId));
    }

    @Test
    void rejectsContractErrors() throws IOException {
        UUID sellerId = UUID.randomUUID();
        String otherSeller = UUID.randomUUID().toString();
        String[] bodies = {
                "",
                "not-json",
                "[]",
                "{}",
                "{\"sellerId\":\"%s\"}".formatted(otherSeller),
                "{\"sellerId\":123}"
        };
        for (String body : bodies) {
            String baseUrl = startServer(exchange -> respond(exchange, 200, body));
            assertThrows(
                    SellerDirectoryContractException.class,
                    () -> client(baseUrl).requireSeller(sellerId),
                    "Body should be rejected: " + body
            );
            stopServer();
        }

        for (int status : new int[]{400, 401, 409, 422}) {
            String baseUrl = startServer(exchange -> respond(exchange, status, "{}"));
            assertThrows(
                    SellerDirectoryContractException.class,
                    () -> client(baseUrl).requireSeller(sellerId),
                    "HTTP " + status + " should be a contract error"
            );
            stopServer();
        }
    }

    @Test
    void rejectsInvalidConstructorArgumentsAndNullSeller() {
        assertThrows(IllegalArgumentException.class, () -> new HttpSellerDirectoryClient(
                null, "http://localhost", "token", Duration.ofSeconds(1), Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new HttpSellerDirectoryClient(
                jsonMapper, " ", "token", Duration.ofSeconds(1), Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new HttpSellerDirectoryClient(
                jsonMapper, "http://localhost", "token", Duration.ZERO, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new HttpSellerDirectoryClient(
                jsonMapper, "http://localhost", "token", Duration.ofSeconds(1), Duration.ZERO));
        assertThrows(NullPointerException.class, () -> new HttpSellerDirectoryClient(
                jsonMapper, "http://localhost", "token", Duration.ofSeconds(1), Duration.ofSeconds(1)
        ).requireSeller(null));
    }

    private HttpSellerDirectoryClient client(String baseUrl) {
        return new HttpSellerDirectoryClient(
                jsonMapper,
                baseUrl,
                "test-token",
                Duration.ofSeconds(2),
                Duration.ofSeconds(2)
        );
    }

    private String startServer(ExchangeHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/sellers/", exchange -> {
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
