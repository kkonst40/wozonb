package com.example.payment.repository;

import com.example.payment.domain.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ManualReconciliationEntry(
        UUID paymentId,
        UUID orderId,
        UUID customerId,
        BigDecimal amount,
        String currency,
        PaymentStatus status,
        int attemptCount,
        int reconciliationAttemptCount,
        int manualRetryCount,
        Instant manualReconciliationSince,
        String lastError,
        Instant createdAt
) {
}
