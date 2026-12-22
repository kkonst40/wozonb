package com.example.payment.messaging.contract;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EventContractTest {

    private final JsonMapper jsonMapper = JsonMapper.builder()
            .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Test
    void deserializesOrderCreatedFixture() throws Exception {
        OrderEvent event = readFixtureAs("order-created.json", OrderEvent.class);

        assertEquals(OrderEventFixtureValues.EVENT_ID, event.eventId());
        assertEquals("OrderCreated", event.eventType());
        assertEquals("Order", event.aggregateType());
        assertEquals(OrderEventFixtureValues.ORDER_ID, event.aggregateId());
        assertEquals(OrderEventFixtureValues.ORDER_ID, event.payload().id());
        assertEquals(OrderEventFixtureValues.CUSTOMER_ID, event.payload().customerId());
        assertEquals(OrderEventFixtureValues.PAYMENT_METHOD_ID, event.payload().paymentMethodId());
        assertEquals("PENDING", event.payload().status());
        assertEquals("USD", event.payload().currency());
        assertEquals(new BigDecimal("42.50"), event.payload().totalAmount());
        assertEquals(1, event.payload().items().size());
        assertEquals("Coffee", event.payload().items().getFirst().productName());
    }

    @Test
    void serializesSucceededPaymentResultInWireFormat() throws Exception {
        PaymentResultEvent event = new PaymentResultEvent(
                UUID.fromString("55555555-5555-5555-5555-555555555555"),
                "PaymentSucceeded",
                UUID.fromString("66666666-6666-6666-6666-666666666666"),
                UUID.fromString("22222222-2222-2222-2222-222222222222"),
                UUID.fromString("33333333-3333-3333-3333-333333333333"),
                "SUCCEEDED",
                new BigDecimal("42.50"),
                "USD",
                "stub-payment:test",
                null,
                Instant.parse("2026-11-28T16:55:00Z")
        );

        JsonNode actual = jsonMapper.readTree(jsonMapper.writeValueAsString(event));

        assertEquals(readFixture("payment-result-succeeded.json"), actual);
    }

    @Test
    void serializesDeclinedPaymentResultInWireFormat() throws Exception {
        PaymentResultEvent event = new PaymentResultEvent(
                UUID.fromString("77777777-7777-7777-7777-777777777777"),
                "PaymentFailed",
                UUID.fromString("66666666-6666-6666-6666-666666666666"),
                UUID.fromString("22222222-2222-2222-2222-222222222222"),
                UUID.fromString("33333333-3333-3333-3333-333333333333"),
                "DECLINED",
                new BigDecimal("42.50"),
                "USD",
                null,
                "Payment declined by gateway",
                Instant.parse("2026-11-28T16:55:00Z")
        );

        JsonNode actual = jsonMapper.readTree(jsonMapper.writeValueAsString(event));

        assertEquals(readFixture("payment-result-declined.json"), actual);
    }

    @Test
    void serializesTimedOutPaymentResultInWireFormat() throws Exception {
        PaymentResultEvent event = new PaymentResultEvent(
                UUID.fromString("99999999-9999-9999-9999-999999999999"),
                "PaymentTimedOut",
                UUID.fromString("66666666-6666-6666-6666-666666666666"),
                UUID.fromString("22222222-2222-2222-2222-222222222222"),
                UUID.fromString("33333333-3333-3333-3333-333333333333"),
                "TIMED_OUT",
                new BigDecimal("42.50"),
                "USD",
                null,
                "Payment gateway outcome remains unknown",
                Instant.parse("2026-11-28T16:55:00Z")
        );

        JsonNode actual = jsonMapper.readTree(jsonMapper.writeValueAsString(event));

        assertEquals(readFixture("payment-result-timed-out.json"), actual);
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

    private static final class OrderEventFixtureValues {
        private static final UUID EVENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
        private static final UUID ORDER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
        private static final UUID CUSTOMER_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
        private static final UUID PAYMENT_METHOD_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

        private OrderEventFixtureValues() {
        }
    }
}
