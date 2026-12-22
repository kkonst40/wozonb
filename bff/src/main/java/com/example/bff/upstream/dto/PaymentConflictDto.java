package com.example.bff.upstream.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentConflictDto(
        UUID id,
        UUID eventId,
        UUID orderId,
        UUID paymentId,
        String reason,
        String currentOrderStatus,
        String incomingStatus,
        String eventType,
        BigDecimal amount,
        String currency,
        Instant detectedAt,
        Instant resolvedAt,
        String resolution,
        String resolvedBy,
        String notes
) {
}
