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
@Table(name = "stock_reservations")
public class StockReservationEntity {

    @Id
    @Column(name = "order_id")
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReservationStatus status;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "confirmed_late", nullable = false)
    private boolean confirmedLate;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected StockReservationEntity() {
    }

    public StockReservationEntity(UUID orderId, Instant expiresAt, Instant now) {
        this.orderId = orderId;
        this.status = ReservationStatus.ACTIVE;
        this.expiresAt = expiresAt;
        this.confirmedLate = false;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void confirm(boolean late, Instant now) {
        this.status = ReservationStatus.CONFIRMED;
        this.confirmedLate = late;
        this.updatedAt = now;
    }

    public void release(Instant now) {
        this.status = ReservationStatus.RELEASED;
        this.updatedAt = now;
    }

    public void expire(Instant now) {
        this.status = ReservationStatus.EXPIRED;
        this.updatedAt = now;
    }

    public boolean isExpiredAt(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public UUID getOrderId() {
        return orderId;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public boolean isConfirmedLate() {
        return confirmedLate;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
