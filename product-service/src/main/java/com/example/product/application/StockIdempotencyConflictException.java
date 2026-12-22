package com.example.product.application;

public class StockIdempotencyConflictException extends RuntimeException {

    public StockIdempotencyConflictException(String idempotencyKey) {
        super("Idempotency-Key was already used with a different stock adjustment: " + idempotencyKey);
    }
}
