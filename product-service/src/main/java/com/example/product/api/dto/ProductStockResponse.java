package com.example.product.api.dto;

import java.time.Instant;
import java.util.UUID;

public record ProductStockResponse(
        UUID productId,
        int onHand,
        int reserved,
        int available,
        Integer lowStockThreshold,
        boolean lowStock,
        long stockVersion,
        Instant updatedAt
) {
}
