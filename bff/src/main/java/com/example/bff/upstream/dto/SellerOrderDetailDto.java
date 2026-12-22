package com.example.bff.upstream.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record SellerOrderDetailDto(
        UUID orderId,
        String status,
        String currency,
        Instant createdAt,
        String cancellationReason,
        int itemCount,
        long totalQuantity,
        BigDecimal sellerTotalAmount,
        List<SellerOrderItemDto> items
) {
}
