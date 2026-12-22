package com.example.payment.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentView(
        UUID paymentId,
        UUID orderId,
        UUID customerId,
        String status,
        BigDecimal amount,
        String currency,
        UUID paymentMethodId,
        String cardBrand,
        String cardLast4,
        String declineCode,
        String lastError,
        String gatewayReference,
        int attemptCount,
        int reconciliationAttemptCount,
        int manualRetryCount,
        Instant manualReconciliationSince,
        Instant createdAt,
        Instant completedAt
) {
}
