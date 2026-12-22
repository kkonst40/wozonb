package com.example.order.application;

import java.math.BigDecimal;

public record SellerOrderItemResult(
        int lineNumber,
        java.util.UUID productId,
        String productName,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal lineTotal
) {
}
