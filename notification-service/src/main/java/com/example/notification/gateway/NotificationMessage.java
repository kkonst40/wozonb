package com.example.notification.gateway;

import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationType;

import java.util.UUID;

public record NotificationMessage(
        UUID notificationId,
        UUID orderId,
        UUID customerId,
        NotificationChannel channel,
        NotificationType type,
        String recipient,
        String subject,
        String body
) {
}
