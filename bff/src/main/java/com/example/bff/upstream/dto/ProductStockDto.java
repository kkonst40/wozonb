package com.example.bff.upstream.dto;

import java.time.Instant;
import java.util.UUID;

public record ProductStockDto(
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
