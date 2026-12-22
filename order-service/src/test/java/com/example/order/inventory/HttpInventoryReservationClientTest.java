package com.example.order.inventory;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpInventoryReservationClientTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsReservationRequestAndAcceptsActiveReservation() throws IOException {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        String baseUrl = startServer(exchange -> {
            method.set(exchange.getRequestMethod());
            path.set(exchange.getRequestURI().getPath());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 201, reservationResponse(orderId, productId, 2));
        });

        client(baseUrl).reserve(orderId, List.of(new InventoryItem(productId, 2)));

        assertEquals("POST", method.get());
        assertEquals("/api/inventory/reservations", path.get());
        assertTrue(body.get().contains(orderId.toString()));
        assertTrue(body.get().contains(productId.toString()));
    }

    @Test
    void mapsInsufficientStockToTypedException() throws IOException {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> respond(exchange, 409, """
                {
                  "code": "insufficient_stock",
                  "detail": "Insufficient stock",
                  "items": [
                    {"productId": "%s", "requested": 5, "available": 2}
                  ]
                }
                """.formatted(productId)));

        InsufficientStockException exception = assertThrows(
                InsufficientStockException.class,
                () -> client(baseUrl).reserve(orderId, List.of(new InventoryItem(productId, 5)))
        );

        assertEquals(1, exception.getShortages().size());
        assertEquals(productId, exception.getShortages().getFirst().productId());
        assertEquals(5, exception.getShortages().getFirst().requested());
        assertEquals(2, exception.getShortages().getFirst().available());
    }

    @Test
    void mapsProductUnavailableToTypedException() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 409, """
                {"code":"product_not_available","detail":"Product is not active"}
                """));

        assertThrows(
                InventoryProductUnavailableException.class,
                () -> client(baseUrl).reserve(
                        UUID.randomUUID(),
                        List.of(new InventoryItem(UUID.randomUUID(), 1))
                )
        );
    }

    @Test
    void mapsNonActiveReservationToConflict() throws IOException {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> respond(
                exchange,
                200,
                reservationResponse(orderId, productId, 1).replace("\"ACTIVE\"", "\"EXPIRED\"")
        ));

        assertThrows(
                InventoryReservationConflictException.class,
                () -> client(baseUrl).reserve(orderId, List.of(new InventoryItem(productId, 1)))
        );
    }

    @Test
    void treatsServiceUnavailableAsTransient() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 503, """
                {"code":"internal_error","detail":"try later"}
                """));

        assertThrows(
                InventoryUnavailableException.class,
                () -> client(baseUrl).reserve(
                        UUID.randomUUID(),
                        List.of(new InventoryItem(UUID.randomUUID(), 1))
                )
        );
    }

    @Test
    void acceptsNotFoundOnReleaseAsAlreadyReleased() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 404, """
                {"code":"reservation_not_found","detail":"not found"}
                """));

        client(baseUrl).release(UUID.randomUUID());
    }

    @Test
    void acceptsSuccessfulRelease() throws IOException {
        AtomicReference<String> path = new AtomicReference<>();
        String baseUrl = startServer(exchange -> {
            path.set(exchange.getRequestURI().getPath());
            respond(exchange, 200, "{}");
        });
        UUID orderId = UUID.randomUUID();

        client(baseUrl).release(orderId);

        assertEquals(
                "/api/inventory/reservations/" + orderId + "/release",
                path.get()
        );
    }

    @Test
    void mapsUnavailableReleaseToTransientException() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 503, """
                {"code":"internal_error","detail":"try later"}
                """));

        assertThrows(
                InventoryUnavailableException.class,
                () -> client(baseUrl).release(UUID.randomUUID())
        );
    }

    @Test
    void rejectsReservationResponseWithMismatchedOrderId() throws IOException {
        UUID requestedOrderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> respond(
                exchange,
                201,
                reservationResponse(UUID.randomUUID(), productId, 1)
        ));

        assertThrows(
                InventoryContractException.class,
                () -> client(baseUrl).reserve(
                        requestedOrderId,
                        List.of(new InventoryItem(productId, 1))
                )
        );
    }

    @Test
    void rejectsReservationResponseWithMismatchedItems() throws IOException {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> respond(exchange, 201, """
                {
                  "orderId": "%s",
                  "status": "ACTIVE",
                  "items": [{"productId": "%s", "quantity": 1}],
                  "expiresAt": "2026-12-10T13:00:00Z"
                }
                """.formatted(orderId, productId)));

        assertThrows(
                InventoryContractException.class,
                () -> client(baseUrl).reserve(
                        orderId,
                        List.of(new InventoryItem(productId, 2))
                )
        );
    }

    @Test
    void rejectsMalformedReservationResponse() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 201, "not-json"));

        assertThrows(
                InventoryContractException.class,
                () -> client(baseUrl).reserve(
                        UUID.randomUUID(),
                        List.of(new InventoryItem(UUID.randomUUID(), 1))
                )
        );
    }

    @Test
    void mapsReservationConflictCodeToConflictException() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 409, """
                {"code":"reservation_conflict","detail":"already reserved"}
                """));

        assertThrows(
                InventoryReservationConflictException.class,
                () -> client(baseUrl).reserve(
                        UUID.randomUUID(),
                        List.of(new InventoryItem(UUID.randomUUID(), 1))
                )
        );
    }

    @Test
    void mapsProductNotFoundToTypedException() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 404, """
                {"code":"product_not_found","detail":"Product is missing"}
                """));

        assertThrows(
                InventoryProductUnavailableException.class,
                () -> client(baseUrl).reserve(
                        UUID.randomUUID(),
                        List.of(new InventoryItem(UUID.randomUUID(), 1))
                )
        );
    }

    private InventoryReservationClient client(String baseUrl) {
        return new HttpInventoryReservationClient(
                jsonMapper,
                baseUrl,
                Duration.ofSeconds(2),
                Duration.ofSeconds(2)
        );
    }

    private String reservationResponse(UUID orderId, UUID productId, int quantity) {
        return """
                {
                  "orderId": "%s",
                  "status": "ACTIVE",
                  "items": [{"productId": "%s", "quantity": %d}],
                  "expiresAt": "2026-12-10T13:00:00Z",
                  "confirmedLate": false,
                  "createdAt": "2026-12-10T12:30:00Z",
                  "updatedAt": "2026-12-10T12:30:00Z"
                }
                """.formatted(orderId, productId, quantity);
    }

    private String startServer(Handler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/api/inventory/reservations", exchange -> {
            try {
                handler.handle(exchange);
            } finally {
                exchange.close();
            }
        });
        server.start();
        return "http://localhost:" + server.getAddress().getPort();
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    @FunctionalInterface
    private interface Handler {
        void handle(HttpExchange exchange) throws IOException;
    }
}
