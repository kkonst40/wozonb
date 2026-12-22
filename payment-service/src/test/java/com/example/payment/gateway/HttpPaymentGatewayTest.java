package com.example.payment.gateway;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HttpPaymentGatewayTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsChargeContractAcceptedByGateway() throws IOException {
        PaymentCharge charge = new PaymentCharge(
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("42.50"),
                "USD"
        );
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> idempotencyKey = new AtomicReference<>();
        AtomicReference<JsonNode> body = new AtomicReference<>();
        String baseUrl = startServer(exchange -> {
            path.set(exchange.getRequestURI().getPath());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            idempotencyKey.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            body.set(jsonMapper.readTree(exchange.getRequestBody()));
            respond(exchange, 200, """
                    {"status":"APPROVED","gatewayReference":"gw_test"}
                    """);
        });

        PaymentGatewayResult result = gateway(baseUrl).charge(charge, "payment:test");

        assertEquals(PaymentGatewayResult.Status.APPROVED, result.status());
        assertEquals("gw_test", result.gatewayReference());
        assertEquals("/v1/charges", path.get());
        assertEquals("Bearer local-dev-token", authorization.get());
        assertEquals("payment:test", idempotencyKey.get());
        assertEquals(charge.paymentId().toString(), body.get().get("paymentId").asString());
        assertEquals(charge.orderId().toString(), body.get().get("orderId").asString());
        assertEquals(0, charge.amount().compareTo(body.get().get("amount").decimalValue()));
        assertEquals("USD", body.get().get("currency").asString());
    }

    @Test
    void mapsDeclinedResponseWithoutError() throws IOException {
        PaymentCharge charge = charge();
        String baseUrl = startServer(exchange -> respond(exchange, 200, """
                {"status":"DECLINED","gatewayReference":"gw_test","error":{"code":"insufficient_funds","message":"Insufficient balance"}}
                """));

        PaymentGatewayResult result = gateway(baseUrl).charge(charge, "payment:test");

        assertEquals(PaymentGatewayResult.Status.DECLINED, result.status());
        assertEquals("gw_test", result.gatewayReference());
    }

    @Test
    void treatsServiceUnavailableAsTransient() throws IOException {
        PaymentCharge charge = charge();
        String baseUrl = startServer(exchange -> respond(
                exchange,
                503,
                """
                        {"error":{"code":"gateway_unavailable","message":"Temporary payment gateway failure"}}
                        """
        ));

        assertThrows(
                TransientPaymentGatewayException.class,
                () -> gateway(baseUrl).charge(charge, "payment:test")
        );
    }

    @Test
    void treatsIdempotencyConflictAsUnknownOutcomeThatRequiresReconciliation() throws IOException {
        PaymentCharge charge = charge();
        String baseUrl = startServer(exchange -> respond(
                exchange,
                409,
                """
                        {"error":{"code":"idempotency_conflict","message":"Idempotency key was reused"}}
                        """
        ));

        assertThrows(
                UnknownPaymentOutcomeException.class,
                () -> gateway(baseUrl).charge(charge, "payment:test")
        );
    }

    @Test
    void looksUpChargeByStableIdempotencyKey() throws IOException {
        PaymentCharge expectedCharge = charge();
        AtomicReference<String> path = new AtomicReference<>();
        String baseUrl = startServer(exchange -> {
            path.set(exchange.getRequestURI().toString());
            respond(exchange, 200, """
                    {
                      "status":"APPROVED",
                      "gatewayReference":"gw_reconciled",
                      "request":{
                        "paymentId":"%s",
                        "orderId":"%s",
                        "customerId":null,
                        "paymentMethodId":null,
                        "mandateId":null,
                        "amount":42.50,
                        "currency":"USD",
                        "capture":true,
                        "initiator":"MERCHANT",
                        "storedCredential":{"reason":"UNSCHEDULED","usage":"SUBSEQUENT","previousTransactionId":null}
                      }
                    }
                    """.formatted(expectedCharge.paymentId(), expectedCharge.orderId()));
        });

        PaymentLookupResult result = gateway(baseUrl).lookupCharge(expectedCharge, "payment:reconcile");

        assertEquals(PaymentLookupResult.Status.FOUND, result.status());
        assertEquals("gw_reconciled", result.result().gatewayReference());
        assertEquals("/v1/charges/lookup?idempotencyKey=payment:reconcile", path.get());
    }

    @Test
    void treatsNotFoundLookupAsDefinitiveAbsence() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 404, """
                {"error":{"code":"charge_not_found","message":"No charge recorded"}}
                """));

        assertEquals(
                PaymentLookupResult.Status.NOT_FOUND,
                gateway(baseUrl).lookupCharge(charge(), "payment:missing").status()
        );
    }

    @Test
    void treatsCreatedStatusAsSuccessfulCharge() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 201, """
                {"status":"APPROVED","gatewayReference":"gw_created"}
                """));

        PaymentGatewayResult result = gateway(baseUrl).charge(charge(), "payment:test");

        assertEquals(PaymentGatewayResult.Status.APPROVED, result.status());
        assertEquals("gw_created", result.gatewayReference());
    }

    @Test
    void approvedResponseWithoutReferenceBecomesUnknownOutcome() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 200, """
                {"status":"APPROVED"}
                """));

        assertThrows(
                UnknownPaymentOutcomeException.class,
                () -> gateway(baseUrl).charge(charge(), "payment:test")
        );
    }

    @Test
    void declinedFallbackUsesErrorCodeAsDeclineCode() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 200, """
                {"status":"DECLINED","error":{"code":"card_declined","message":"Declined"}}
                """));

        PaymentGatewayResult result = gateway(baseUrl).charge(charge(), "payment:test");

        assertEquals(PaymentGatewayResult.Status.DECLINED, result.status());
        assertEquals("card_declined", result.declineCode());
    }

    @Test
    void lookupWithoutOriginalRequestBecomesUnknownOutcome() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 200, """
                {"status":"APPROVED","gatewayReference":"gw_1"}
                """));

        assertThrows(
                UnknownPaymentOutcomeException.class,
                () -> gateway(baseUrl).lookupCharge(charge(), "payment:test")
        );
    }

    @Test
    void treatsTooManyRequestsAsTransient() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 429, "{}"));

        assertThrows(
                TransientPaymentGatewayException.class,
                () -> gateway(baseUrl).charge(charge(), "payment:test")
        );
    }

    @Test
    void treatsRedirectAndInfrastructureStatusesAsTransient() throws IOException {
        for (int status : new int[]{302, 401, 403, 404, 405}) {
            String baseUrl = startServer(exchange -> respond(exchange, status, "{}"));
            assertThrows(
                    TransientPaymentGatewayException.class,
                    () -> gateway(baseUrl).charge(charge(), "payment:test"),
                    "HTTP " + status + " should be transient"
            );
            stopServer();
            server = null;
        }
    }

    @Test
    void treatsBusinessRejectionAsPermanent() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 400, """
                {"error":{"code":"invalid_mandate","message":"Payment mandate is invalid"}}
                """));

        assertThrows(
                PermanentPaymentGatewayException.class,
                () -> gateway(baseUrl).charge(charge(), "payment:test")
        );
    }

    @Test
    void rejectsInvalidConstructorArguments() {
        assertThrows(IllegalArgumentException.class, () -> new HttpPaymentGateway(
                jsonMapper, " ", "token", Duration.ofSeconds(1), Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new HttpPaymentGateway(
                jsonMapper, "http://localhost", "token", Duration.ZERO, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new HttpPaymentGateway(
                jsonMapper, "http://localhost", "token", Duration.ofSeconds(1), Duration.ZERO));
    }

    private PaymentCharge charge() {
        return new PaymentCharge(
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("42.50"),
                "USD"
        );
    }

    private HttpPaymentGateway gateway(String baseUrl) {
        return new HttpPaymentGateway(
                jsonMapper,
                baseUrl,
                "local-dev-token",
                Duration.ofSeconds(2),
                Duration.ofSeconds(2)
        );
    }

    private String startServer(ExchangeHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/charges", exchange -> {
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
