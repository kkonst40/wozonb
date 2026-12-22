package com.example.cart.application;

import java.util.UUID;

public record AddCartItemCommand(
        UUID productId,
        int quantity,
        String currency
) {
}
