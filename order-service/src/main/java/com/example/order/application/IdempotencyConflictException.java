package com.example.order.application;

public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException() {
        super("Idempotency key was reused with a different order request");
    }
}
