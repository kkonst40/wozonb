package com.example.payment.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(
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
