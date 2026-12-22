package com.example.product.application;

import java.util.UUID;

public class ProductVersionConflictException extends RuntimeException {

    public ProductVersionConflictException(UUID productId) {
        super("Product version conflict: " + productId);
    }
}
