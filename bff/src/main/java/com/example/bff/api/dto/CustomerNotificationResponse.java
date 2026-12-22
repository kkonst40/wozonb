package com.example.bff.api.dto;

import java.time.Instant;
import java.util.UUID;

public record CustomerNotificationResponse(
        UUID id,
        UUID orderId,
        String type,
        String subject,
        String body,
        String status,
        Instant createdAt,
        Instant readAt
) {
}
