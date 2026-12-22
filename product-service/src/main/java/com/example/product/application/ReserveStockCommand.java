package com.example.product.application;

import java.util.List;
import java.util.UUID;

public record ReserveStockCommand(
        UUID orderId,
        List<ReserveStockItemCommand> items
) {
    public record ReserveStockItemCommand(UUID productId, int quantity) {
    }
}
