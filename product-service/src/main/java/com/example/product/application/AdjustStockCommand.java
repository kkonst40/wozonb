package com.example.product.application;

import com.example.product.domain.StockAdjustmentType;

public record AdjustStockCommand(
        int delta,
        StockAdjustmentType type,
        String reason
) {
}
