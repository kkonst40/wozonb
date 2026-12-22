package com.example.order.application;

import java.math.BigDecimal;
import java.util.UUID;

public record ResolvedOrderItem(
        UUID productId,
        String productName,
        int quantity,
        BigDecimal unitPrice,
        UUID sellerId
) {

    public ResolvedOrderItem(
            UUID productId,
            String productName,
            int quantity,
            BigDecimal unitPrice
    ) {
        this(productId, productName, quantity, unitPrice, null);
    }
}
