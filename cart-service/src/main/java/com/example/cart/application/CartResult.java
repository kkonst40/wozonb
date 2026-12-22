package com.example.cart.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CartResult(
        UUID customerId,
        String currency,
        List<CartItemResult> items,
        int totalQuantity,
        Instant updatedAt
) {
}
