package com.example.payment.outbox;

import java.util.UUID;

public record OutboxMessage(
        UUID eventId,
        UUID paymentId,
        UUID orderId,
        String eventType,
        String payload,
        int attempts,
        UUID claimToken
) {
}
