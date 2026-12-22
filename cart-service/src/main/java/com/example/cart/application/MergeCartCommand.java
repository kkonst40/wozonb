package com.example.cart.application;

import java.util.List;
import java.util.UUID;

public record MergeCartCommand(
        String currency,
        List<MergeCartItemCommand> items
) {

    public record MergeCartItemCommand(UUID productId, int quantity) {
    }
}
