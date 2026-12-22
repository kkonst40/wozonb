package com.example.notification.domain;

import java.util.UUID;

public record NotificationAttempt(
        UUID notificationId,
        UUID orderId,
        UUID customerId,
        NotificationChannel channel,
        NotificationType type,
        String recipient,
        String subject,
        String body,
        int attemptCount,
        String lastError
) {
}
