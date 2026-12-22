package com.example.order.messaging.contract;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EventContractTest {

    private final JsonMapper jsonMapper = JsonMapper.builder()
            .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Test
    void serializesOrderCreatedEventInWireFormat() throws Exception {
        OrderCreatedEvent event = new OrderCreatedEvent(
                UUID.fromString("11111111-1111-1111-1111-111111111111"),
                OrderCreatedEvent.EVENT_TYPE,
                OrderCreatedEvent.AGGREGATE_TYPE,
                UUID.fromString("22222222-2222-2222-2222-222222222222"),
                Instant.parse("2026-11-28T12:00:00Z"),
                new OrderCreatedEvent.Payload(
                        UUID.fromString("22222222-2222-2222-2222-222222222222"),
                        UUID.fromString("33333333-3333-3333-3333-333333333333"),
                        UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"),
                        "PENDING",
                        "USD",
                        new BigDecimal("42.50"),
                        Instant.parse("2026-11-28T12:00:00Z"),
                        List.of(new OrderCreatedEvent.Item(
                                1,
                                UUID.fromString("44444444-4444-4444-4444-444444444444"),
                                "Coffee",
                                2,
                                new BigDecimal("21.25")
                        ))
                )
        );

        JsonNode actual = jsonMapper.readTree(jsonMapper.writeValueAsString(event));
        JsonNode expected = readFixture("order-created.json");

        assertEquals(expected, actual);
    }

    @Test
    void deserializesPaymentResultSucceededFixture() throws Exception {
        PaymentResultEvent event = readFixtureAs("payment-result-succeeded.json", PaymentResultEvent.class);

        assertEquals("PaymentSucceeded", event.eventType());
        assertEquals("SUCCEEDED", event.status());
        assertEquals(new BigDecimal("42.50"), event.amount());
        assertEquals("USD", event.currency());
        assertEquals("stub-payment:test", event.gatewayReference());
        assertEquals(null, event.failureReason());
        assertEquals(Instant.parse("2026-11-28T16:55:00Z"), event.occurredAt());
    }

    @Test
    void deserializesPaymentResultDeclinedFixture() throws Exception {
        PaymentResultEvent event = readFixtureAs("payment-result-declined.json", PaymentResultEvent.class);

        assertEquals("PaymentFailed", event.eventType());
        assertEquals("DECLINED", event.status());
        assertEquals("Payment declined by gateway", event.failureReason());
    }

    @Test
    void deserializesPaymentResultTimedOutFixture() throws Exception {
        PaymentResultEvent event = readFixtureAs("payment-result-timed-out.json", PaymentResultEvent.class);

        assertEquals("PaymentTimedOut", event.eventType());
        assertEquals("TIMED_OUT", event.status());
        assertEquals("Payment gateway outcome remains unknown", event.failureReason());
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
