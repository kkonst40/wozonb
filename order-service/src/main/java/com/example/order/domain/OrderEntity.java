package com.example.order.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "orders")
public class OrderEntity {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "payment_method_id")
    private UUID paymentMethodId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "idempotency_key", length = 255)
    private String idempotencyKey;

    @Column(name = "request_hash", length = 64)
    private String requestHash;

    @Column(name = "request_hash_version", nullable = false)
    private int requestHashVersion = 1;

    @Column(name = "cancellation_reason", length = 32)
    private String cancellationReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderItemEntity> items = new ArrayList<>();

    protected OrderEntity() {
    }

    public OrderEntity(
            UUID id,
            UUID customerId,
            UUID paymentMethodId,
            OrderStatus status,
            String currency,
            BigDecimal totalAmount,
            Instant createdAt,
            String idempotencyKey,
            String requestHash,
            int requestHashVersion
    ) {
        this.id = id;
        this.customerId = customerId;
        this.paymentMethodId = paymentMethodId;
        this.status = status;
        this.currency = currency;
        this.totalAmount = totalAmount;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.requestHashVersion = requestHashVersion;
    }

    public void addItem(OrderItemEntity item) {
        items.add(item);
        item.setOrder(this);
    }

    public UUID getId() {
        return id;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getPaymentMethodId() {
        return paymentMethodId;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public List<OrderItemEntity> getItems() {
        return List.copyOf(items);
    }

    public String getRequestHash() {
        return requestHash;
    }

    public int getRequestHashVersion() {
        return requestHashVersion;
    }

    public String getCancellationReason() {
        return cancellationReason;
    }

    public void applyPaymentResult(OrderStatus paymentStatus) {
        if (status == OrderStatus.PENDING) {
            status = paymentStatus;
            updatedAt = Instant.now();
        }
    }
}
