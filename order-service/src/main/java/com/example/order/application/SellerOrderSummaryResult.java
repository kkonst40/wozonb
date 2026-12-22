package com.example.order.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record SellerOrderSummaryResult(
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
