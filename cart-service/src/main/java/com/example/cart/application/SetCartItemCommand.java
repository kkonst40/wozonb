package com.example.cart.application;

public record SetCartItemCommand(
        int quantity,
        String currency
) {
}
