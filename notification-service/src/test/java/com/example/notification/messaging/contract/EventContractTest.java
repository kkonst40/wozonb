package com.example.notification.messaging.contract;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EventContractTest {

    private final JsonMapper jsonMapper = JsonMapper.builder()
            .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Test
    void deserializesOrderCreatedFixture() throws Exception {
        OrderEvent event = readFixtureAs("order-created.json", OrderEvent.class);

        assertEquals(
                UUID.fromString("11111111-1111-1111-1111-111111111111"),
                event.eventId()
        );
        assertEquals("OrderCreated", event.eventType());
        assertEquals("Order", event.aggregateType());
        assertEquals(
                UUID.fromString("22222222-2222-2222-2222-222222222222"),
                event.aggregateId()
        );
        assertEquals(
                UUID.fromString("33333333-3333-3333-3333-333333333333"),
                event.payload().customerId()
        );
        assertEquals(
                UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"),
                event.payload().paymentMethodId()
        );
        assertEquals(new BigDecimal("42.50"), event.payload().totalAmount());
        assertEquals("Coffee", event.payload().items().getFirst().productName());
    }

    @Test
    void deserializesSucceededPaymentResultFixture() throws Exception {
        PaymentResultEvent event = readFixtureAs(
                "payment-result-succeeded.json",
                PaymentResultEvent.class
        );

        assertEquals("PaymentSucceeded", event.eventType());
        assertEquals("SUCCEEDED", event.status());
        assertEquals(new BigDecimal("42.50"), event.amount());
        assertEquals("stub-payment:test", event.gatewayReference());
        assertNull(event.failureReason());
    }

    @Test
    void deserializesTimedOutPaymentResultFixture() throws Exception {
        PaymentResultEvent event = readFixtureAs(
                "payment-result-timed-out.json",
                PaymentResultEvent.class
        );

        assertEquals("PaymentTimedOut", event.eventType());
        assertEquals("TIMED_OUT", event.status());
        assertEquals("Payment gateway outcome remains unknown", event.failureReason());
    }

    @Test
    void deserializesDeclinedPaymentResultFixture() throws Exception {
        PaymentResultEvent event = readFixtureAs(
                "payment-result-declined.json",
                PaymentResultEvent.class
        );

        assertEquals("PaymentFailed", event.eventType());
        assertEquals("DECLINED", event.status());
        assertEquals("Payment declined by gateway", event.failureReason());
    }

    @Test
    void serializesSentNotificationEventInWireFormat() throws Exception {
        NotificationEvent event = new NotificationEvent(
                UUID.fromString("88888888-8888-8888-8888-888888888888"),
                "NotificationSent",
                UUID.fromString("99999999-9999-9999-9999-999999999999"),
                UUID.fromString("22222222-2222-2222-2222-222222222222"),
                UUID.fromString("33333333-3333-3333-3333-333333333333"),
                "PAYMENT_SUCCEEDED",
                "EMAIL",
                "customer-33333333-3333-3333-3333-333333333333@example.com",
                "SENT",
                null,
                Instant.parse("2026-11-28T16:56:00Z")
        );

        JsonNode actual = jsonMapper.readTree(jsonMapper.writeValueAsString(event));

        assertEquals(readFixture("notification-sent.json"), actual);
    }

    @Test
    void serializesAcceptedNotificationEventInWireFormat() throws Exception {
        NotificationEvent event = new NotificationEvent(
                UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc"),
                "NotificationAccepted",
                UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd"),
                UUID.fromString("22222222-2222-2222-2222-222222222222"),
                UUID.fromString("33333333-3333-3333-3333-333333333333"),
                "PAYMENT_SUCCEEDED",
                "EMAIL",
                "customer-33333333-3333-3333-3333-333333333333@example.com",
                "ACCEPTED",
                null,
                Instant.parse("2026-11-28T16:56:00Z")
        );

        JsonNode actual = jsonMapper.readTree(jsonMapper.writeValueAsString(event));

        assertEquals(readFixture("notification-accepted.json"), actual);
    }

    @Test
    void serializesFailedNotificationEventInWireFormat() throws Exception {
        NotificationEvent event = new NotificationEvent(
                UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"),
                "NotificationFailed",
                UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"),
                UUID.fromString("22222222-2222-2222-2222-222222222222"),
                UUID.fromString("33333333-3333-3333-3333-333333333333"),
                "PAYMENT_FAILED",
                "EMAIL",
                "customer-33333333-3333-3333-3333-333333333333@example.com",
                "FAILED",
                "Provider unavailable",
                Instant.parse("2026-11-28T16:57:00Z")
        );

        JsonNode actual = jsonMapper.readTree(jsonMapper.writeValueAsString(event));

        assertEquals(readFixture("notification-failed.json"), actual);
    }

    private JsonNode readFixture(String name) throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/contracts/" + name)) {
            if (stream == null) {
                throw new IllegalStateException("Missing contract fixture " + name);
            }
            return jsonMapper.readTree(stream);
        }
    }

    private <T> T readFixtureAs(String name, Class<T> type) throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/contracts/" + name)) {
            if (stream == null) {
                throw new IllegalStateException("Missing contract fixture " + name);
            }
            return jsonMapper.readValue(stream, type);
        }
    }
}
