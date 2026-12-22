package com.example.product.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "stock_adjustments")
public class StockAdjustmentEntity {

    @Id
    @Column(name = "idempotency_key", length = 255)
    private String idempotencyKey;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(nullable = false)
    private int delta;

    @Enumerated(EnumType.STRING)
    @Column(name = "adjustment_type", nullable = false, length = 20)
    private StockAdjustmentType adjustmentType;

    @Column(nullable = false, length = 500)
    private String reason;

    @Column(name = "result_on_hand")
    private Integer resultOnHand;

    @Column(name = "result_reserved")
    private Integer resultReserved;

    @Column(name = "result_low_stock_threshold")
    private Integer resultLowStockThreshold;

    @Column(name = "result_stock_version")
    private Long resultStockVersion;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected StockAdjustmentEntity() {
    }

    public StockAdjustmentEntity(
            String idempotencyKey,
            UUID productId,
            String requestHash,
            int delta,
            StockAdjustmentType adjustmentType,
            String reason,
            Instant createdAt
    ) {
        this.idempotencyKey = idempotencyKey;
        this.productId = productId;
        this.requestHash = requestHash;
        this.delta = delta;
        this.adjustmentType = adjustmentType;
        this.reason = reason;
        this.createdAt = createdAt;
    }

    public void recordResult(int onHand, int reserved, Integer lowStockThreshold, long stockVersion) {
        this.resultOnHand = onHand;
        this.resultReserved = reserved;
        this.resultLowStockThreshold = lowStockThreshold;
        this.resultStockVersion = stockVersion;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public UUID getProductId() {
        return productId;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public Integer getResultOnHand() {
        return resultOnHand;
    }

    public Integer getResultReserved() {
        return resultReserved;
    }

    public Integer getResultLowStockThreshold() {
        return resultLowStockThreshold;
    }

    public Long getResultStockVersion() {
        return resultStockVersion;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
