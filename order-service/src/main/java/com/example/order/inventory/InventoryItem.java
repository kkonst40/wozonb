package com.example.order.inventory;

import java.util.UUID;

public record InventoryItem(UUID productId, int quantity) {
}
