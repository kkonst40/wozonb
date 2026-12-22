package com.example.cart.application;

import java.time.Instant;
import java.util.UUID;

public record CartItemResult(
        UUID productId,
        int quantity,
        Instant addedAt,
        Instant updatedAt
) {
}
