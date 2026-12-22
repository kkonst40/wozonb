package com.example.order.catalog;

import java.math.BigDecimal;
import java.util.UUID;

public record CatalogProduct(
        UUID id,
        String name,
        BigDecimal unitPrice,
        String currency,
        boolean active,
        UUID sellerId
) {

    public CatalogProduct(
            UUID id,
            String name,
            BigDecimal unitPrice,
            String currency,
            boolean active
    ) {
        this(id, name, unitPrice, currency, active, null);
    }
}
