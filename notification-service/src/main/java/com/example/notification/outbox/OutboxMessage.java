package com.example.notification.outbox;

import java.util.UUID;

public record OutboxMessage(
        UUID eventId,
        UUID notificationId,
        UUID orderId,
        String eventType,
        String payload,
        int attempts,
        UUID claimToken
) {
}
