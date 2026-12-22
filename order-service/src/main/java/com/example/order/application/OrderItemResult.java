package com.example.order.application;

import java.math.BigDecimal;
import java.util.UUID;

public record OrderItemResult(
        int lineNumber,
        UUID productId,
        String productName,
        int quantity,
        BigDecimal unitPrice
) {
}
