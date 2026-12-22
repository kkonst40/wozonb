package com.example.notification.api.dto;

import java.time.Instant;
import java.util.UUID;

public record NotificationResponse(
        UUID id,
        UUID orderId,
        UUID paymentId,
        UUID customerId,
        String channel,
        String type,
        String recipient,
        String subject,
        String body,
        String status,
        int attemptCount,
        String lastError,
        Instant createdAt,
        Instant acceptedAt,
        Instant sentAt,
        Instant readAt
) {
}
