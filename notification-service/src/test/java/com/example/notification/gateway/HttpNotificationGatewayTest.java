package com.example.notification.gateway;

import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationType;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HttpNotificationGatewayTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsNotificationContractAcceptedByProvider() throws IOException {
        NotificationMessage message = message();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> idempotencyKey = new AtomicReference<>();
        AtomicReference<String> requestId = new AtomicReference<>();
        AtomicReference<JsonNode> body = new AtomicReference<>();
        String baseUrl = startServer(exchange -> {
            path.set(exchange.getRequestURI().getPath());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            idempotencyKey.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            requestId.set(exchange.getRequestHeaders().getFirst("X-Request-Id"));
            body.set(jsonMapper.readTree(exchange.getRequestBody()));
            respond(exchange, 202, """
                    {"notificationId":"%s","status":"ACCEPTED"}
                    """.formatted(message.notificationId()));
        });

        assertEquals(
                NotificationDeliveryResult.ACCEPTED,
                gateway(baseUrl).send(message, "notification:" + message.notificationId())
        );

        assertEquals("/v1/notifications", path.get());
        assertEquals("Bearer local-dev-token", authorization.get());
        assertEquals("notification:" + message.notificationId(), idempotencyKey.get());
        assertNotNull(requestId.get());
        assertNotNull(UUID.fromString(requestId.get()));
        assertEquals(message.notificationId().toString(), body.get().get("notificationId").asString());
        assertEquals(message.orderId().toString(), body.get().get("orderId").asString());
        assertEquals(message.customerId().toString(), body.get().get("customerId").asString());
        assertEquals("EMAIL", body.get().get("channel").asString());
        assertEquals("ORDER_CREATED", body.get().get("type").asString());
        assertEquals(message.recipient(), body.get().get("recipient").asString());
        assertEquals(message.subject(), body.get().get("subject").asString());
        assertEquals(message.body(), body.get().get("body").asString());
    }

    @Test
    void onlyExplicitDeliveryAcknowledgementMapsToDelivered() throws IOException {
        NotificationMessage message = message();
        String baseUrl = startServer(exchange -> respond(exchange, 200, """
                {"notificationId":"%s","status":"DELIVERED"}
                """.formatted(message.notificationId())));

        assertEquals(
                NotificationDeliveryResult.DELIVERED,
                gateway(baseUrl).send(message, "notification:" + message.notificationId())
        );
    }

    @Test
    void treatsServiceUnavailableAsTransient() throws IOException {
        NotificationMessage message = message();
        String baseUrl = startServer(exchange -> respond(
                exchange,
                503,
                """
                        {"error":{"code":"unavailable","message":"try later"}}
                        """
        ));

        assertThrows(
                TransientNotificationException.class,
                () -> gateway(baseUrl).send(message, "notification:" + message.notificationId())
        );
    }

    @Test
    void treatsTooManyRequestsAsTransient() throws IOException {
        NotificationMessage message = message();
        String baseUrl = startServer(exchange -> respond(exchange, 429, "{}"));

        assertThrows(
                TransientNotificationException.class,
                () -> gateway(baseUrl).send(message, "notification:" + message.notificationId())
        );
    }

    @Test
    void acceptedResponseBodyDoesNotUpgradeToDelivered() throws IOException {
        NotificationMessage message = message();
        String baseUrl = startServer(exchange -> respond(exchange, 202, """
                {"notificationId":"%s","status":"DELIVERED"}
                """.formatted(message.notificationId())));

        assertEquals(
                NotificationDeliveryResult.ACCEPTED,
                gateway(baseUrl).send(message, "notification:" + message.notificationId())
        );
    }

    @Test
    void blankSuccessfulBodyMeansAcceptedOnly() throws IOException {
        NotificationMessage message = message();
        String baseUrl = startServer(exchange -> respond(exchange, 200, ""));

        assertEquals(
                NotificationDeliveryResult.ACCEPTED,
                gateway(baseUrl).send(message, "notification:" + message.notificationId())
        );
    }

    @Test
    void sentStatusIsCaseInsensitive() throws IOException {
        NotificationMessage message = message();
        String baseUrl = startServer(exchange -> respond(exchange, 200, """
                {"notificationId":"%s","status":"sent"}
                """.formatted(message.notificationId())));

        assertEquals(
                NotificationDeliveryResult.DELIVERED,
                gateway(baseUrl).send(message, "notification:" + message.notificationId())
        );
    }

    @Test
    void invalidSuccessfulBodyFallsBackToAccepted() throws IOException {
        NotificationMessage message = message();
        String baseUrl = startServer(exchange -> respond(exchange, 200, "not-json"));

        assertEquals(
                NotificationDeliveryResult.ACCEPTED,
                gateway(baseUrl).send(message, "notification:" + message.notificationId())
        );
    }

    @Test
    void rejectsInvalidConstructorArguments() {
        assertThrows(IllegalArgumentException.class, () -> new HttpNotificationGateway(
                jsonMapper, " ", "token", Duration.ofSeconds(1), Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new HttpNotificationGateway(
                jsonMapper, "http://localhost", "token", Duration.ZERO, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new HttpNotificationGateway(
                jsonMapper, "http://localhost", "token", Duration.ofSeconds(1), Duration.ZERO));
    }

    @Test
    void treatsValidationErrorAsPermanent() throws IOException {
        NotificationMessage message = message();
        String baseUrl = startServer(exchange -> respond(
                exchange,
                400,
                """
                        {"error":{"code":"validation_error","message":"unsupported notification type"}}
                        """
        ));

        assertThrows(
                PermanentNotificationException.class,
                () -> gateway(baseUrl).send(message, "notification:" + message.notificationId())
        );
    }

    @Test
    void treatsIdempotencyConflictAsPermanent() throws IOException {
        NotificationMessage message = message();
        String baseUrl = startServer(exchange -> respond(
                exchange,
                409,
                """
                        {"error":{"code":"idempotency_conflict","message":"request differs"}}
                        """
        ));

        assertThrows(
                PermanentNotificationException.class,
                () -> gateway(baseUrl).send(message, "notification:" + message.notificationId())
        );
    }

    @Test
    void treatsRequestTimeoutAndPreconditionFailedAsTransient() throws IOException {
        NotificationMessage message = message();
        for (int status : new int[]{408, 425}) {
            String baseUrl = startServer(exchange -> respond(exchange, status, "{}"));
            assertThrows(
                    TransientNotificationException.class,
                    () -> gateway(baseUrl).send(message, "notification:" + message.notificationId()),
                    "HTTP " + status + " should be transient"
            );
            stopServer();
            server = null;
        }
    }

    @Test
    void treatsUnexpectedRedirectAndNoContentResponsesAppropriately() throws IOException {
        NotificationMessage message = message();
        String redirectUrl = startServer(exchange -> {
            exchange.getResponseHeaders().set("Location", "http://example.com");
            exchange.sendResponseHeaders(302, -1);
        });
        assertThrows(
                PermanentNotificationException.class,
                () -> gateway(redirectUrl).send(message, "notification:" + message.notificationId())
        );
        stopServer();

        String noContentUrl = startServer(exchange -> exchange.sendResponseHeaders(204, -1));
        assertEquals(
                NotificationDeliveryResult.ACCEPTED,
                gateway(noContentUrl).send(message, "notification:" + message.notificationId())
        );
    }

    private NotificationMessage message() {
        return new NotificationMessage(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                NotificationChannel.EMAIL,
                NotificationType.ORDER_CREATED,
                "customer@example.com",
                "Order received",
                "Hello"
        );
    }

    private HttpNotificationGateway gateway(String baseUrl) {
        return new HttpNotificationGateway(
                jsonMapper,
                baseUrl,
                "local-dev-token",
                Duration.ofSeconds(2),
                Duration.ofSeconds(2)
        );
    }

    private String startServer(ExchangeHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/notifications", exchange -> {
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
