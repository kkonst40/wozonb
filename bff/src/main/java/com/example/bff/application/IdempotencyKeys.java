package com.example.bff.application;

public final class IdempotencyKeys {

    private static final int MAX_LENGTH = 255;

    private IdempotencyKeys() {
    }

    public static String require(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BffInvalidIdempotencyKeyException("Idempotency-Key header is required");
        }
        if (idempotencyKey.length() > MAX_LENGTH) {
            throw new BffInvalidIdempotencyKeyException(
                    "Idempotency-Key must not exceed " + MAX_LENGTH + " characters"
            );
        }
        return idempotencyKey;
    }
}
