package com.example.product.application;

import java.util.UUID;

public class StockVersionConflictException extends RuntimeException {

    private final UUID productId;
    private final long currentStockVersion;

    public StockVersionConflictException(UUID productId, long currentStockVersion) {
        super("Stock version conflict for product " + productId
                + "; current version is " + currentStockVersion);
        this.productId = productId;
        this.currentStockVersion = currentStockVersion;
    }

    public UUID getProductId() {
        return productId;
    }

    public long getCurrentStockVersion() {
        return currentStockVersion;
    }
}
