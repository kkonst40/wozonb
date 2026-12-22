package com.example.product.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ProductResult(
        UUID id,
        String sku,
        UUID sellerId,
        String name,
        String description,
        BigDecimal unitPrice,
        String currency,
        boolean active,
        int availableQuantity,
        Integer lowStockThreshold,
        boolean lowStock,
        long stockVersion,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
}
