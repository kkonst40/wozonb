package com.example.product.application;

import com.example.product.domain.ReservationStatus;

import java.util.UUID;

public class ReservationConflictException extends RuntimeException {

    private final UUID orderId;
    private final ReservationStatus status;

    public ReservationConflictException(UUID orderId, ReservationStatus status) {
        super("Reservation " + orderId + " is " + status);
        this.orderId = orderId;
        this.status = status;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public ReservationStatus getStatus() {
        return status;
    }
}
