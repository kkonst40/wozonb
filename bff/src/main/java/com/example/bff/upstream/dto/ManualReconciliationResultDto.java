package com.example.bff.upstream.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ManualReconciliationResultDto(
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
