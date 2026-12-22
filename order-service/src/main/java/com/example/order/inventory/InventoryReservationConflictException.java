package com.example.order.inventory;

public class InventoryReservationConflictException extends RuntimeException {

    public InventoryReservationConflictException(String message) {
        super(message);
    }
}
