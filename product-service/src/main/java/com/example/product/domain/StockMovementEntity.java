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
@Table(name = "stock_movements")
public class StockMovementEntity {

    @Id
    private UUID id;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "order_id")
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "movement_type", nullable = false, length = 30)
    private StockMovementType movementType;

    @Column(name = "on_hand_delta", nullable = false)
    private int onHandDelta;

    @Column(name = "reserved_delta", nullable = false)
    private int reservedDelta;

    @Column(name = "on_hand_after", nullable = false)
    private int onHandAfter;

    @Column(name = "reserved_after", nullable = false)
    private int reservedAfter;

    @Column(name = "stock_version_after", nullable = false)
    private long stockVersionAfter;

    @Column(length = 500)
    private String reason;

    @Column(name = "adjustment_key", length = 255)
    private String adjustmentKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected StockMovementEntity() {
    }

    public StockMovementEntity(
            UUID id,
            UUID productId,
            UUID orderId,
            StockMovementType movementType,
            int onHandDelta,
            int reservedDelta,
            int onHandAfter,
            int reservedAfter,
            long stockVersionAfter,
            String reason,
            String adjustmentKey,
            Instant createdAt
    ) {
        this.id = id;
        this.productId = productId;
        this.orderId = orderId;
        this.movementType = movementType;
        this.onHandDelta = onHandDelta;
        this.reservedDelta = reservedDelta;
        this.onHandAfter = onHandAfter;
        this.reservedAfter = reservedAfter;
        this.stockVersionAfter = stockVersionAfter;
        this.reason = reason;
        this.adjustmentKey = adjustmentKey;
        this.createdAt = createdAt;
    }
}
