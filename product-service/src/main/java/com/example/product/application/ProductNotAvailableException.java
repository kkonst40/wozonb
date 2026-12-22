package com.example.product.application;

import java.util.UUID;

public class ProductNotAvailableException extends RuntimeException {

    private final UUID productId;

    public ProductNotAvailableException(UUID productId) {
        super("Product is not available: " + productId);
        this.productId = productId;
    }

    public UUID getProductId() {
        return productId;
    }
}
