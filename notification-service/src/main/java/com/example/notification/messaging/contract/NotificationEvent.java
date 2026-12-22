package com.example.notification.messaging.contract;

import java.time.Instant;
import java.util.UUID;

public record NotificationEvent(
        UUID eventId,
        String eventType,
        UUID notificationId,
        UUID orderId,
        UUID customerId,
        String type,
        String channel,
        String recipient,
        String status,
        String failureReason,
        Instant occurredAt
) {

    public static final String EVENT_TYPE_SENT = "NotificationSent";
    public static final String EVENT_TYPE_ACCEPTED = "NotificationAccepted";
    public static final String EVENT_TYPE_FAILED = "NotificationFailed";
}
