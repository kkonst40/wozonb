package com.example.product.application;

import java.util.UUID;

public class StockNotInitializedException extends RuntimeException {

    public StockNotInitializedException(UUID productId) {
        super("Stock is not initialized for product: " + productId);
    }
}
