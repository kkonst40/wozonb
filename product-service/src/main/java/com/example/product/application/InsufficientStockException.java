package com.example.product.application;

import java.util.List;
import java.util.UUID;

public class InsufficientStockException extends RuntimeException {

    private final List<StockShortage> shortages;

    public InsufficientStockException(List<StockShortage> shortages) {
        super("Insufficient stock for " + shortages.size() + " product(s)");
        this.shortages = List.copyOf(shortages);
    }

    public List<StockShortage> getShortages() {
        return shortages;
    }

    public record StockShortage(UUID productId, int requested, int available) {
    }
}
