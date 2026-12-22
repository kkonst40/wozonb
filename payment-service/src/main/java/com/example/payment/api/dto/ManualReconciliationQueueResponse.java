package com.example.payment.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ManualReconciliationQueueResponse(
        UUID paymentId,
        UUID orderId,
        String status,
        int attemptCount,
        int reconciliationAttemptCount,
        int manualRetryCount,
        Instant manualReconciliationSince,
        BigDecimal amount,
        String currency,
        String lastError,
        Instant createdAt
) {
}
