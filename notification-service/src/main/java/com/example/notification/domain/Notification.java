package com.example.notification.domain;

import java.time.Instant;
import java.util.UUID;

public record Notification(
        UUID id,
        UUID orderId,
        UUID paymentId,
        UUID customerId,
        NotificationChannel channel,
        NotificationType type,
        String recipient,
        String subject,
        String body,
        NotificationStatus status,
        int attemptCount,
        String lastError,
        Instant createdAt,
        Instant acceptedAt,
        Instant sentAt,
        Instant readAt
) {
}
