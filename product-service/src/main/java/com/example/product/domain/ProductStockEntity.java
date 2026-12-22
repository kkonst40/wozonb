package com.example.product.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "product_stock")
public class ProductStockEntity {

    @Id
    @Column(name = "product_id")
    private UUID productId;

    @Column(name = "on_hand_quantity", nullable = false)
    private int onHandQuantity;

    @Column(name = "reserved_quantity", nullable = false)
    private int reservedQuantity;

    @Column(name = "low_stock_threshold")
    private Integer lowStockThreshold;

    @Column(name = "stock_version", nullable = false)
    private long stockVersion;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ProductStockEntity() {
    }

    public ProductStockEntity(
            UUID productId,
            int onHandQuantity,
            Integer lowStockThreshold,
            Instant updatedAt
    ) {
        this.productId = productId;
        this.onHandQuantity = onHandQuantity;
        this.reservedQuantity = 0;
        this.lowStockThreshold = lowStockThreshold;
        this.stockVersion = 0;
        this.updatedAt = updatedAt;
    }

    public void reserve(int quantity, Instant now) {
        reservedQuantity += quantity;
        stockVersion++;
        updatedAt = now;
    }

    public void confirm(int quantity, Instant now) {
        onHandQuantity -= quantity;
        reservedQuantity -= quantity;
        stockVersion++;
        updatedAt = now;
    }

    public void release(int quantity, Instant now) {
        reservedQuantity -= quantity;
        stockVersion++;
        updatedAt = now;
    }

    public void lateConfirm(int quantity, Instant now) {
        onHandQuantity -= quantity;
        stockVersion++;
        updatedAt = now;
    }

    public void setOnHand(int quantity, Instant now) {
        onHandQuantity = quantity;
        stockVersion++;
        updatedAt = now;
    }

    public void adjust(int delta, Instant now) {
        onHandQuantity += delta;
        stockVersion++;
        updatedAt = now;
    }

    public int available() {
        return onHandQuantity - reservedQuantity;
    }

    public boolean isLowStock() {
        return lowStockThreshold != null && available() <= lowStockThreshold;
    }

    public UUID getProductId() {
        return productId;
    }

    public int getOnHandQuantity() {
        return onHandQuantity;
    }

    public int getReservedQuantity() {
        return reservedQuantity;
    }

    public Integer getLowStockThreshold() {
        return lowStockThreshold;
    }

    public long getStockVersion() {
        return stockVersion;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
