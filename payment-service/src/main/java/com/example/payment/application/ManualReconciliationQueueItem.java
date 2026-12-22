package com.example.payment.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ManualReconciliationQueueItem(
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
