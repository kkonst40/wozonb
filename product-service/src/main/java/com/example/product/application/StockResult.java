package com.example.product.application;

import com.example.product.domain.ProductStockEntity;

import java.time.Instant;
import java.util.UUID;

public record StockResult(
        UUID productId,
        int onHand,
        int reserved,
        int available,
        Integer lowStockThreshold,
        boolean lowStock,
        long stockVersion,
        Instant updatedAt
) {

    public static StockResult from(ProductStockEntity stock) {
        return new StockResult(
                stock.getProductId(),
                stock.getOnHandQuantity(),
                stock.getReservedQuantity(),
                stock.available(),
                stock.getLowStockThreshold(),
                stock.isLowStock(),
                stock.getStockVersion(),
                stock.getUpdatedAt()
        );
    }
}
