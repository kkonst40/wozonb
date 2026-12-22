package com.example.cart.api.dto;

import java.time.Instant;
import java.util.UUID;

public record CartItemResponse(
        UUID productId,
        int quantity,
        Instant addedAt,
        Instant updatedAt
) {
}
