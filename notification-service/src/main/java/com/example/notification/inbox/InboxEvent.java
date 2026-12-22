package com.example.notification.inbox;

import java.util.UUID;

public record InboxEvent(
        UUID eventId,
        String eventType,
        String aggregateType,
        UUID aggregateId,
        String payload
) {
}
