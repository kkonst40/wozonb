package com.example.payment.application;

import com.example.payment.domain.PaymentAttempt;
import com.example.payment.domain.PaymentStatus;
import com.example.payment.messaging.contract.PaymentResultEvent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PaymentResultFactoryTest {

    private final PaymentResultFactory resultFactory = new PaymentResultFactory();
    private final PaymentAttempt attempt = new PaymentAttempt(
            UUID.randomUUID(),
            UUID.randomUUID(),
            new BigDecimal("42.50"),
            "USD",
            "payment:1",
            1
    );

    @Test
    void createsSucceededResultEvent() {
        PaymentResultEvent event = resultFactory.create(attempt, PaymentStatus.SUCCEEDED, "gateway-1", null);

        assertEquals("PaymentSucceeded", event.eventType());
        assertEquals("SUCCEEDED", event.status());
        assertEquals(attempt.paymentId(), event.paymentId());
        assertEquals(attempt.orderId(), event.orderId());
        assertEquals(new BigDecimal("42.50"), event.amount());
        assertEquals("USD", event.currency());
        assertEquals("gateway-1", event.gatewayReference());
        assertNull(event.failureReason());
    }

    @Test
    void createsFailedResultEvent() {
        PaymentResultEvent event = resultFactory.create(
                attempt,
                PaymentStatus.FAILED,
                null,
                "Gateway unavailable"
        );

        assertEquals("PaymentFailed", event.eventType());
        assertEquals("FAILED", event.status());
        assertEquals("Gateway unavailable", event.failureReason());
    }
}
