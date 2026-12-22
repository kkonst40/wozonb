package com.example.notification.application;

import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationType;

public record NotificationDraft(
        NotificationChannel channel,
        NotificationType type,
        String recipient,
        String subject,
        String body
) {
}
