package com.example.payment.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ManualReconciliationResult(
        UUID paymentId,
        UUID orderId,
        String status,
        String outcome,
        int manualRetryCount,
        Instant manualReconciliationSince,
        BigDecimal amount,
        String currency,
        String lastError,
        Instant createdAt
) {
}
