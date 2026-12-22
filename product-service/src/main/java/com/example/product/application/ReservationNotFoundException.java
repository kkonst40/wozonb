package com.example.product.application;

import java.util.UUID;

public class ReservationNotFoundException extends RuntimeException {

    public ReservationNotFoundException(UUID orderId) {
        super("Reservation not found: " + orderId);
    }
}
