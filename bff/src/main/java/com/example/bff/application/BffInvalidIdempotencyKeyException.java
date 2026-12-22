package com.example.bff.application;

public class BffInvalidIdempotencyKeyException extends RuntimeException {

    public BffInvalidIdempotencyKeyException(String message) {
        super(message);
    }
}
