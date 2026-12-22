package com.example.product.application;

import java.math.BigDecimal;

public record UpdateProductCommand(
        String name,
        String description,
        BigDecimal unitPrice,
        String currency,
        boolean active,
        Integer lowStockThreshold,
        long version
) {
}
