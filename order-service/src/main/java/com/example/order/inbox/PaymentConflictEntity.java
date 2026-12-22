package com.example.order.inbox;

import com.example.order.application.PaymentConflictReason;
import com.example.order.application.PaymentConflictResolution;
import com.example.order.domain.OrderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_conflicts")
public class PaymentConflictEntity {

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false, unique = true)
    private UUID eventId;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "payment_id", nullable = false)
    private UUID paymentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "current_order_status", nullable = false, length = 20)
    private OrderStatus currentOrderStatus;

    @Column(name = "incoming_status", nullable = false, length = 20)
    private String incomingStatus;

    @Column(name = "event_type", nullable = false, length = 40)
    private String eventType;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 64)
    private PaymentConflictReason reason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String payload;

    @Column(name = "detected_at", nullable = false, updatable = false)
    private Instant detectedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(length = 64)
    private String resolution;

    @Column(name = "resolved_by", length = 255)
    private String resolvedBy;

    @Column(columnDefinition = "text")
    private String notes;

    protected PaymentConflictEntity() {
    }

    public PaymentConflictEntity(
            UUID id,
            UUID eventId,
            UUID orderId,
            UUID paymentId,
            OrderStatus currentOrderStatus,
            String incomingStatus,
            String eventType,
            BigDecimal amount,
            String currency,
            PaymentConflictReason reason,
            String payload,
            Instant detectedAt
    ) {
        this.id = id;
        this.eventId = eventId;
        this.orderId = orderId;
        this.paymentId = paymentId;
        this.currentOrderStatus = currentOrderStatus;
        this.incomingStatus = incomingStatus;
        this.eventType = eventType;
        this.amount = amount;
        this.currency = currency;
        this.reason = reason;
        this.payload = payload;
        this.detectedAt = detectedAt;
    }

    public void resolve(
            PaymentConflictResolution resolution,
            String resolvedBy,
            String notes,
            Instant resolvedAt
    ) {
        if (this.resolvedAt != null) {
            throw new IllegalStateException("Payment conflict is already resolved");
        }
        this.resolution = resolution.name();
        this.resolvedBy = resolvedBy;
        this.notes = notes;
        this.resolvedAt = resolvedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getEventId() {
        return eventId;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public OrderStatus getCurrentOrderStatus() {
        return currentOrderStatus;
    }

    public String getIncomingStatus() {
        return incomingStatus;
    }

    public String getEventType() {
        return eventType;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentConflictReason getReason() {
        return reason;
    }

    public Instant getDetectedAt() {
        return detectedAt;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public String getResolution() {
        return resolution;
    }

    public String getResolvedBy() {
        return resolvedBy;
    }

    public String getNotes() {
        return notes;
    }
}
