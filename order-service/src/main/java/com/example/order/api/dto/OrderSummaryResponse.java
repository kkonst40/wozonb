package com.example.order.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record OrderSummaryResponse(
        UUID id,
        UUID customerId,
        UUID paymentMethodId,
        String status,
        String currency,
        BigDecimal totalAmount,
        Instant createdAt,
        String cancellationReason
) {
}
