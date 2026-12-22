package com.example.bff.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CustomerPaymentResponse(
        UUID paymentId,
        UUID orderId,
        String status,
        BigDecimal amount,
        String currency,
        String cardBrand,
        String cardLast4,
        String failureReason,
        Instant createdAt,
        Instant completedAt
) {
}
