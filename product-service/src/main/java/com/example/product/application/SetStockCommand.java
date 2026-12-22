package com.example.product.application;

public record SetStockCommand(
        int onHand,
        String reason,
        long stockVersion
) {
}
