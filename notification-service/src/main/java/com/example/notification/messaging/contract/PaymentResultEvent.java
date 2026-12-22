package com.example.notification.messaging.contract;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentResultEvent(
        UUID eventId,
        String eventType,
        UUID paymentId,
        UUID orderId,
        UUID customerId,
        String status,
        BigDecimal amount,
        String currency,
        String gatewayReference,
        String failureReason,
        Instant occurredAt
) {
}
