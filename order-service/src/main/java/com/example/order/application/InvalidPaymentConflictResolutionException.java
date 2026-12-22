package com.example.order.application;

public class InvalidPaymentConflictResolutionException extends RuntimeException {

    public InvalidPaymentConflictResolutionException(String message) {
        super(message);
    }
}
