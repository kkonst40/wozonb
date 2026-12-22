package com.example.order.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record SellerOrderDetailResult(
        UUID orderId,
        String status,
        String currency,
        Instant createdAt,
        String cancellationReason,
        int itemCount,
        long totalQuantity,
        BigDecimal sellerTotalAmount,
        List<SellerOrderItemResult> items
) {
}
