package com.example.cart.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CartResponse(
        UUID customerId,
        String currency,
        List<CartItemResponse> items,
        int totalQuantity,
        Instant updatedAt
) {
}
