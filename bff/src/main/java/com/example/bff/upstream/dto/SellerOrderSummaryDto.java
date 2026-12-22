package com.example.bff.upstream.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record SellerOrderSummaryDto(
        UUID orderId,
        String status,
        String currency,
        Instant createdAt,
        String cancellationReason,
        int itemCount,
        long totalQuantity,
        BigDecimal sellerTotalAmount
) {
}
