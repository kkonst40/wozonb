package com.example.order.application;

import java.util.UUID;

public record CreateOrderItemCommand(
        UUID productId,
        int quantity
) {
}
