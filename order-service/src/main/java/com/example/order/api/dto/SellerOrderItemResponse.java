package com.example.order.api.dto;

import java.math.BigDecimal;

public record SellerOrderItemResponse(
        int lineNumber,
        java.util.UUID productId,
        String productName,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal lineTotal
) {
}
