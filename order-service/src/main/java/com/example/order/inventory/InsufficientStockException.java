package com.example.order.inventory;

import java.util.List;

public class InsufficientStockException extends RuntimeException {

    private final List<InventoryShortage> shortages;

    public InsufficientStockException(List<InventoryShortage> shortages) {
        super("Insufficient stock for " + shortages.size() + " product(s)");
        this.shortages = List.copyOf(shortages);
    }

    public List<InventoryShortage> getShortages() {
        return shortages;
    }
}
