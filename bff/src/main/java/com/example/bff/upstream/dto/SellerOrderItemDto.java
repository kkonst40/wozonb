package com.example.bff.upstream.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record SellerOrderItemDto(
        int lineNumber,
        UUID productId,
        String productName,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal lineTotal
) {
}
