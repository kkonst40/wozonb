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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HttpPaymentGatewayPaymentMethodsTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void fetchesAndConfirmsPaymentMethods() throws IOException {
        String active = """
                {"paymentMethodId":"pm_active","customerId":"customer","mandateId":"mandate_1",
                 "mandateType":"UNSCHEDULED","termsVersion":"2026-12",
                 "networkTransactionId":"nti_1","status":"ACTIVE",
                 "card":{"brand":"visa","last4":"4242","expMonth":12,"expYear":2030,"fingerprint":"fp_1"}}
                """;
        String pending = """
                {"paymentMethodId":"pm_3ds","customerId":"customer","mandateType":"UNSCHEDULED",
                 "termsVersion":"2026-12","status":"REQUIRES_ACTION",
                 "challenge":{"challengeId":"ch_1"},
                 "card":{"brand":"visa","last4":"3220","expMonth":12,"expYear":2030}}
                """;
        String confirmed = """
                {"paymentMethodId":"pm_3ds","customerId":"customer","mandateId":"mandate_2",
                 "mandateType":"UNSCHEDULED","termsVersion":"2026-12",
                 "networkTransactionId":"nti_2","status":"ACTIVE",
                 "card":{"brand":"visa","last4":"3220","expMonth":12,"expYear":2030}}
                """;
        AtomicReference<JsonNode> confirmBody = new AtomicReference<>();
        String baseUrl = startServer(exchange -> {
            String path = exchange.getRequestURI().getPath();
            if ("GET".equals(exchange.getRequestMethod()) && path.endsWith("/pm_active")) {
                respond(exchange, 200, active);
            } else if ("GET".equals(exchange.getRequestMethod()) && path.endsWith("/pm_3ds")) {
                respond(exchange, 200, pending);
            } else if ("POST".equals(exchange.getRequestMethod()) && path.endsWith("/pm_3ds/confirm")) {
                confirmBody.set(jsonMapper.readTree(exchange.getRequestBody()));
                respond(exchange, 200, confirmed);
            } else {
                respond(exchange, 404, "{}");
            }
        });

        HttpPaymentGateway gateway = gateway(baseUrl);
        PaymentMethodDetails activeDetails = gateway.fetchPaymentMethod("pm_active");
        assertEquals(GatewayPaymentMethodStatus.ACTIVE, activeDetails.status());
        assertEquals("4242", activeDetails.card().last4());
        assertEquals("mandate_1", activeDetails.providerMandateId());

        PaymentMethodDetails pendingDetails = gateway.fetchPaymentMethod("pm_3ds");
        assertEquals(GatewayPaymentMethodStatus.REQUIRES_ACTION, pendingDetails.status());
        assertEquals("ch_1", pendingDetails.challengeId());

        PaymentMethodDetails confirmedDetails = gateway.confirmPaymentMethod("pm_3ds", "ch_1");
        assertEquals(GatewayPaymentMethodStatus.ACTIVE, confirmedDetails.status());
        assertEquals("nti_2", confirmedDetails.networkTransactionId());
        assertEquals("ch_1", confirmBody.get().get("challengeId").asString());
    }

    @Test
    void rejectsUnknownPaymentMethodOnFetch() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 404, """
                {"error":{"code":"payment_method_not_found","message":"payment method not found"}}
                """));

        assertThrows(
                PermanentPaymentGatewayException.class,
                () -> gateway(baseUrl).fetchPaymentMethod("pm_missing")
        );
    }

    @Test
    void rejectsUnknownPaymentMethodOnConfirm() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 404, """
                {"error":{"code":"payment_method_not_found","message":"payment method not found"}}
                """));

        assertThrows(
                PermanentPaymentGatewayException.class,
                () -> gateway(baseUrl).confirmPaymentMethod("pm_missing", "ch_missing")
        );
    }

    @Test
    void rejectsUnsupportedPaymentMethodStatus() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 200, """
                {"paymentMethodId":"pm_bad","status":"REVOKED",
                 "card":{"brand":"visa","last4":"4242","expMonth":12,"expYear":2030}}
                """));

        assertThrows(
                PermanentPaymentGatewayException.class,
                () -> gateway(baseUrl).fetchPaymentMethod("pm_bad")
        );
    }

    @Test
    void sendsStoredCredentialFieldsInMitCharge() throws IOException {
        AtomicReference<JsonNode> body = new AtomicReference<>();
        String baseUrl = startServer(exchange -> {
            body.set(jsonMapper.readTree(exchange.getRequestBody()));
            respond(exchange, 200, """
                    {"status":"APPROVED","gatewayReference":"ch_1","gatewayPaymentId":"pay_1",
                     "authorizationCode":"A1B2C3","networkTransactionId":"nti_2",
                     "card":{"brand":"visa","last4":"4242"},"threeDSecureStatus":"NOT_REQUIRED"}
                    """);
        });

        PaymentCharge charge = new PaymentCharge(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("42.50"),
                "USD",
                "pm_active",
                "mandate_1",
                "nti_1",
                true,
                "MERCHANT",
                "UNSCHEDULED",
                "SUBSEQUENT"
        );

        PaymentGatewayResult result = gateway(baseUrl).charge(charge, "payment:1");

        assertEquals(PaymentGatewayResult.Status.APPROVED, result.status());
        assertEquals("ch_1", result.gatewayReference());
        assertEquals("pay_1", result.gatewayPaymentId());
        assertEquals("A1B2C3", result.authorizationCode());
        assertEquals("nti_2", result.networkTransactionId());
        assertNotNull(result.card());
        assertEquals("4242", result.card().last4());
        assertEquals("NOT_REQUIRED", result.threeDsStatus());

        assertEquals("pm_active", body.get().get("paymentMethodId").asString());
        assertEquals("mandate_1", body.get().get("mandateId").asString());
        assertEquals("MERCHANT", body.get().get("initiator").asString());
        assertEquals("SUBSEQUENT", body.get().get("storedCredential").get("usage").asString());
        assertEquals("nti_1", body.get().get("storedCredential").get("previousTransactionId").asString());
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
        server.createContext("/v1/payment_methods/", exchange -> {
            try {
                handler.handle(exchange);
            } finally {
                exchange.close();
            }
        });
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
