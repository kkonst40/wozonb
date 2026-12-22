package com.example.order.inventory;

import java.util.UUID;

public record InventoryShortage(UUID productId, int requested, int available) {
}
