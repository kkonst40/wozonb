package com.example.bff.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record CustomerCartResponse(
        List<CustomerCartItemResponse> items,
        int totalQuantity,
        BigDecimal totalAmount,
        String currency,
        Instant updatedAt
) {
}
