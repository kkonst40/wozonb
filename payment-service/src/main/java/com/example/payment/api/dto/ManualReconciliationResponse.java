package com.example.payment.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ManualReconciliationResponse(
        UUID paymentId,
        UUID orderId,
        String status,
        String outcome,
        int manualRetryCount,
        Instant manualReconciliationSince,
        BigDecimal amount,
        String currency,
        String message,
        Instant createdAt
) {
}
