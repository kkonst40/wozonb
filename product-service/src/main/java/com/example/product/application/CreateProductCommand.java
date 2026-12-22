package com.example.product.application;

import java.math.BigDecimal;
import java.util.UUID;

public record CreateProductCommand(
        String sku,
        UUID sellerId,
        String name,
        String description,
        BigDecimal unitPrice,
        String currency,
        boolean active,
        Integer initialQuantity,
        Integer lowStockThreshold
) {
}
