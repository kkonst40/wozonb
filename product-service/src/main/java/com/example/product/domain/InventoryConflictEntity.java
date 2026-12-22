package com.example.product.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "inventory_conflicts")
public class InventoryConflictEntity {

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false, unique = true)
    private UUID eventId;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "incoming_status", length = 20)
    private String incomingStatus;

    @Column(name = "event_type", length = 40)
    private String eventType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 64)
    private InventoryConflictReason reason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String payload;

    @Column(name = "detected_at", nullable = false)
    private Instant detectedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(length = 64)
    private String resolution;

    @Column(columnDefinition = "text")
    private String notes;

    protected InventoryConflictEntity() {
    }

    public InventoryConflictEntity(
            UUID id,
            UUID eventId,
            UUID orderId,
            UUID paymentId,
            String incomingStatus,
            String eventType,
            InventoryConflictReason reason,
            String payload,
            Instant detectedAt
    ) {
        this.id = id;
        this.eventId = eventId;
        this.orderId = orderId;
        this.paymentId = paymentId;
        this.incomingStatus = incomingStatus;
        this.eventType = eventType;
        this.reason = reason;
        this.payload = payload;
        this.detectedAt = detectedAt;
    }
}
