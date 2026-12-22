package com.example.bff.api.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record CustomerCartItemResponse(
        UUID productId,
        int quantity,
        boolean available,
        String unavailableReason,
        CustomerProductResponse product,
        BigDecimal lineTotal
) {
}
