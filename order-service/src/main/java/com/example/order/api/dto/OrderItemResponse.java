package com.example.order.api.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record OrderItemResponse(
        int lineNumber,
        UUID productId,
        String productName,
        int quantity,
        BigDecimal unitPrice
) {
}
