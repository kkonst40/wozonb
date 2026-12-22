package com.example.bff.upstream.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record OrderItemDto(
        int lineNumber,
        UUID productId,
        String productName,
        int quantity,
        BigDecimal unitPrice
) {
}
