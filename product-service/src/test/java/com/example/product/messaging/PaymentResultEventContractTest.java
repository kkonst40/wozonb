package com.example.product.messaging;

import com.example.product.messaging.contract.PaymentResultEvent;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class PaymentResultEventContractTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void readsSucceededFixture() throws Exception {
        PaymentResultEvent event = read("payment-result-succeeded.json");

        assertEquals(UUID.fromString("55555555-5555-5555-5555-555555555555"), event.eventId());
        assertEquals("PaymentSucceeded", event.eventType());
        assertEquals(UUID.fromString("66666666-6666-6666-6666-666666666666"), event.paymentId());
        assertEquals("22222222-2222-2222-2222-222222222222", event.orderId().toString());
        assertEquals(UUID.fromString("33333333-3333-3333-3333-333333333333"), event.customerId());
        assertEquals("SUCCEEDED", event.status());
        assertEquals(0, new BigDecimal("42.50").compareTo(event.amount()));
        assertEquals("USD", event.currency());
        assertEquals("stub-payment:test", event.gatewayReference());
        assertNull(event.failureReason());
        assertEquals(Instant.parse("2026-11-28T16:55:00Z"), event.occurredAt());
        assertNotNull(event.occurredAt());
    }

    @Test
    void readsDeclinedFixture() throws Exception {
        PaymentResultEvent event = read("payment-result-declined.json");

        assertEquals(UUID.fromString("77777777-7777-7777-7777-777777777777"), event.eventId());
        assertEquals("PaymentFailed", event.eventType());
        assertEquals(UUID.fromString("66666666-6666-6666-6666-666666666666"), event.paymentId());
        assertEquals("22222222-2222-2222-2222-222222222222", event.orderId().toString());
        assertEquals(UUID.fromString("33333333-3333-3333-3333-333333333333"), event.customerId());
        assertEquals("DECLINED", event.status());
        assertEquals(0, new BigDecimal("42.50").compareTo(event.amount()));
        assertEquals("USD", event.currency());
        assertNull(event.gatewayReference());
        assertEquals("Payment declined by gateway", event.failureReason());
        assertEquals(Instant.parse("2026-11-28T16:55:00Z"), event.occurredAt());
    }

    @Test
    void readsFailedPaymentStatus() throws Exception {
        PaymentResultEvent event = jsonMapper.readValue("""
                {
                  "eventId": "88888888-8888-4888-8888-888888888888",
                  "eventType": "PaymentFailed",
                  "paymentId": "66666666-6666-6666-6666-666666666666",
                  "orderId": "22222222-2222-2222-2222-222222222222",
                  "customerId": null,
                  "status": "FAILED",
                  "amount": 42.50,
                  "currency": "USD",
                  "gatewayReference": null,
                  "failureReason": "Gateway rejected the operation",
                  "occurredAt": "2026-11-28T16:56:00Z"
                }
                """, PaymentResultEvent.class);

        assertEquals("PaymentFailed", event.eventType());
        assertEquals("FAILED", event.status());
        assertNull(event.customerId());
        assertNotNull(event.occurredAt());
    }

    @Test
    void readsTimedOutFixture() throws Exception {
        PaymentResultEvent event = read("payment-result-timed-out.json");

        assertEquals("PaymentTimedOut", event.eventType());
        assertEquals("TIMED_OUT", event.status());
        assertEquals("Payment gateway outcome remains unknown", event.failureReason());
        assertNull(event.gatewayReference());
    }

    private PaymentResultEvent read(String name) throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/contracts/" + name)) {
            assertNotNull(stream, "Missing contract fixture: " + name);
            return jsonMapper.readValue(
                    new String(stream.readAllBytes(), StandardCharsets.UTF_8),
                    PaymentResultEvent.class
            );
        }
    }
}
